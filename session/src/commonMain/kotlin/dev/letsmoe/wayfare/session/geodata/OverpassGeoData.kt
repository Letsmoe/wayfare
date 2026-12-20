package dev.letsmoe.wayfare.session.geodata

import dev.letsmoe.wayfare.session.GeoData
import dev.letsmoe.wayfare.session.Place
import dev.letsmoe.wayfare.session.PlayArea
import dev.letsmoe.wayfare.session.Region
import dev.letsmoe.wayfare.session.RegionLevel
import dev.letsmoe.wayfare.session.Station
import dev.letsmoe.wayfare.session.StationKind
import dev.letsmoe.wayfare.session.model.LatLon
import io.ktor.client.HttpClient
import io.ktor.client.request.forms.submitForm
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.isSuccess
import io.ktor.http.parameters
import kotlinx.coroutines.delay
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlin.math.roundToLong

/**
 * Stations and district outlines from OpenStreetMap, through the public Overpass API.
 *
 * Overpass instances are free, shared and often busy (HTTP 429/502/504). This client is polite:
 * one query at a time, a clear User-Agent, and a few retries with growing pauses across
 * instances. It is only used when a game is created, never during play. The data is © OpenStreetMap
 * contributors (ODbL) and the app credits it wherever it is shown.
 */
public class OverpassGeoData(
    private val http: HttpClient,
    private val endpoints: List<String> = DEFAULT_ENDPOINTS,
    private val userAgent: String = "Wayfare/0.1 (https://github.com/Letsmoe/wayfare)",
) : GeoData {
    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun stations(
        area: PlayArea,
        kinds: Set<StationKind>,
    ): List<Station> {
        val poly = polyFilter(area)
        val query =
            """
            [out:json][timeout:120];
            (
              node["railway"~"^(station|halt|tram_stop)$"]["name"]($poly);
            );
            out body;
            """.trimIndent()
        val wanted = kinds.sumOf { it.bit }
        val raw =
            query(query).mapNotNull { element ->
                val tags = element["tags"]?.jsonObject ?: return@mapNotNull null
                val name = tags["name"]?.jsonPrimitive?.content ?: return@mapNotNull null
                val bits = kindBits(tags)
                if (bits and wanted == 0) return@mapNotNull null
                val position = latLon(element.getValue("lat").jsonPrimitive.double, element.getValue("lon").jsonPrimitive.double)
                Station("n" + element.getValue("id").jsonPrimitive.long, name, position, StationKind.fromBits(bits))
            }
        return mergeSameName(raw.filter { it.position in area })
    }

    /** OSM's usual levels; without prebuilt files there is no cheap way to know which exist here. */
    override suspend fun regionLevels(area: PlayArea): List<RegionLevel> = USUAL_LEVELS

    /** One query: Overpass knows which boundaries enclose a point (`is_in`). */
    override suspend fun placesAt(point: LatLon): List<Place> {
        val query =
            """
            [out:json][timeout:180];
            is_in(${point.latitude},${point.longitude})->.enclosing;
            relation(pivot.enclosing)["boundary"="administrative"]["admin_level"];
            out geom;
            """.trimIndent()
        return query(query)
            .mapNotNull { element ->
                val level =
                    element["tags"]
                        ?.jsonObject
                        ?.get("admin_level")
                        ?.jsonPrimitive
                        ?.content
                        ?.toIntOrNull()
                val known = USUAL_LEVELS.firstOrNull { it.level == level } ?: return@mapNotNull null
                region(element)?.let { Place(known, it) }
            }.sortedBy { it.level.level }
    }

    override suspend fun regions(
        area: PlayArea,
        level: Int,
    ): List<Region> {
        val query =
            """
            [out:json][timeout:180];
            relation["boundary"="administrative"]["admin_level"="$level"](${polyFilter(area)});
            out geom;
            """.trimIndent()
        return query(query).mapNotNull(::region).sortedBy { it.name }
    }

    /** Overpass's polygon filter: the area's first ring, thinned to keep the query short. */
    private fun polyFilter(area: PlayArea): String {
        val ring = area.rings.maxBy { it.size }
        val step = (ring.size / MAX_POLY_POINTS) + 1
        val points = ring.filterIndexed { i, _ -> i % step == 0 }
        return "poly:\"" + points.joinToString(" ") { "${it.latitude} ${it.longitude}" } + "\""
    }

    /** The same classification as tools/geodata/build.py, so both sources agree. */
    private fun kindBits(tags: JsonObject): Int {
        fun tag(name: String) = tags[name]?.jsonPrimitive?.content
        if (tag("railway") == "tram_stop") return StationKind.Tram.bit
        var bits = 0
        val station = tag("station")
        if (station == "subway" || tag("subway") == "yes") bits = bits or StationKind.Subway.bit
        if (station == "light_rail" || tag("light_rail") == "yes") bits = bits or StationKind.LightRail.bit
        if (tag("tram") == "yes") bits = bits or StationKind.Tram.bit
        val otherMode = station in setOf("subway", "light_rail", "monorail", "funicular", "miniature")
        val mainline = station == null || station == "train" || tag("train") == "yes"
        if (mainline && !otherMode) bits = bits or StationKind.Rail.bit
        return bits
    }

    private fun region(element: JsonObject): Region? {
        val tags = element["tags"]?.jsonObject ?: return null
        val name = tags["name"]?.jsonPrimitive?.content ?: return null
        val segments =
            element["members"]?.jsonArray.orEmpty().mapNotNull { member ->
                val fields = member.jsonObject
                if (fields["type"]?.jsonPrimitive?.content != "way") return@mapNotNull null
                fields["geometry"]?.jsonArray?.map { point ->
                    val p = point.jsonObject
                    latLon(p.getValue("lat").jsonPrimitive.double, p.getValue("lon").jsonPrimitive.double)
                }
            }
        val rings = assembleRings(segments).map { simplify(it + it.first(), SIMPLIFY_METERS).dropLast(1) }.filter { it.size >= 3 }
        if (rings.isEmpty()) return null
        return Region(id = "r" + element.getValue("id").jsonPrimitive.long, name = name, rings = rings)
    }

    // Any failure of one attempt (network, HTTP, malformed JSON) is worth another try elsewhere.
    @Suppress("TooGenericExceptionCaught")
    private suspend fun query(query: String): List<JsonObject> {
        var lastError: Exception? = null
        repeat(ATTEMPTS) { attempt ->
            val endpoint = endpoints[attempt % endpoints.size]
            try {
                val response =
                    http.submitForm(endpoint, parameters { append("data", query) }) {
                        header("User-Agent", userAgent)
                    }
                if (response.status.isSuccess()) {
                    val body = json.parseToJsonElement(response.bodyAsText()).jsonObject
                    return (body["elements"] as? JsonArray).orEmpty().map { it.jsonObject }
                }
                lastError = GeoDataException("${response.status.value} from $endpoint")
            } catch (error: Exception) {
                lastError = error
            }
            delay(BACKOFF_MS * (attempt + 1))
        }
        throw GeoDataException("OpenStreetMap's map servers are busy right now; try again in a minute", lastError)
    }

    /** One station often appears as several nodes (one per line); keep one per name nearby. */
    private fun mergeSameName(stations: List<Station>): List<Station> {
        val kept = mutableListOf<Station>()
        for (station in stations.sortedBy { it.id }) {
            val twin =
                kept.indexOfFirst { other ->
                    other.name == station.name &&
                        kotlin.math.abs(other.position.latE6 - station.position.latE6) < MERGE_E6 &&
                        kotlin.math.abs(other.position.lonE6 - station.position.lonE6) < MERGE_E6
                }
            // Merged nodes keep every kind of transit any of them serves.
            if (twin < 0) kept += station else kept[twin] = kept[twin].copy(kinds = kept[twin].kinds + station.kinds)
        }
        return kept.sortedBy { it.name }
    }

    private fun latLon(
        latitude: Double,
        longitude: Double,
    ) = LatLon((latitude * 1e6).roundToLong(), (longitude * 1e6).roundToLong())

    public companion object {
        /**
         * Public instances, tried in turn. On 2026-12-20 the main one was often at capacity and
         * private.coffee answered with errors, while the VK mirror worked (about 30 s per query).
         */
        public val DEFAULT_ENDPOINTS: List<String> =
            listOf(
                "https://overpass-api.de/api/interpreter",
                "https://maps.mail.ru/osm/tools/overpass/api/interpreter",
                "https://overpass.private.coffee/api/interpreter",
            )
        private val USUAL_LEVELS =
            listOf(
                RegionLevel(4, "States"),
                RegionLevel(6, "Districts"),
                RegionLevel(8, "Cities and towns"),
                RegionLevel(9, "City districts"),
                RegionLevel(10, "Localities"),
            )
        private const val ATTEMPTS = 6
        private const val BACKOFF_MS = 3_000L
        private const val SIMPLIFY_METERS = 25.0
        private const val MAX_POLY_POINTS = 60

        /** About 400 m: nodes of one station farther apart than this are separate stations. */
        private const val MERGE_E6 = 4_000L
    }
}

public class GeoDataException(
    message: String,
    cause: Throwable? = null,
) : Exception(message, cause)
