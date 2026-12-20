package dev.letsmoe.wayfare.session.geodata

import dev.letsmoe.wayfare.session.GeoData
import dev.letsmoe.wayfare.session.Region
import dev.letsmoe.wayfare.session.Station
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
    private val userAgent: String = "Wayfare/0.1 (https://github.com/moritzutcke/wayfare)",
) : GeoData {
    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun stations(
        center: LatLon,
        radiusMeters: Long,
    ): List<Station> {
        val around = "around:$radiusMeters,${center.latitude},${center.longitude}"
        val query =
            """
            [out:json][timeout:60];
            (
              node["railway"~"^(station|halt)$"]["name"]($around);
              node["public_transport"="station"]["name"]($around);
            );
            out body;
            """.trimIndent()
        val elements = query(query)
        val raw =
            elements.mapNotNull { element ->
                val tags = element["tags"]?.jsonObject ?: return@mapNotNull null
                val name = tags["name"]?.jsonPrimitive?.content ?: return@mapNotNull null
                Station(
                    id = "n" + element.getValue("id").jsonPrimitive.long,
                    name = name,
                    position = latLon(element.getValue("lat").jsonPrimitive.double, element.getValue("lon").jsonPrimitive.double),
                )
            }
        return mergeSameName(raw)
    }

    override suspend fun regions(
        center: LatLon,
        radiusMeters: Long,
        adminLevel: Int,
    ): List<Region> {
        val query =
            """
            [out:json][timeout:120];
            relation["boundary"="administrative"]["admin_level"="$adminLevel"](around:$radiusMeters,${center.latitude},${center.longitude});
            out geom;
            """.trimIndent()
        return query(query).mapNotNull(::region).sortedBy { it.name }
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
            val duplicate =
                kept.any { other ->
                    other.name == station.name &&
                        kotlin.math.abs(other.position.latE6 - station.position.latE6) < MERGE_E6 &&
                        kotlin.math.abs(other.position.lonE6 - station.position.lonE6) < MERGE_E6
                }
            if (!duplicate) kept += station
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
        private const val ATTEMPTS = 6
        private const val BACKOFF_MS = 3_000L
        private const val SIMPLIFY_METERS = 25.0

        /** About 400 m: nodes of one station farther apart than this are separate stations. */
        private const val MERGE_E6 = 4_000L
    }
}

public class GeoDataException(
    message: String,
    cause: Throwable? = null,
) : Exception(message, cause)
