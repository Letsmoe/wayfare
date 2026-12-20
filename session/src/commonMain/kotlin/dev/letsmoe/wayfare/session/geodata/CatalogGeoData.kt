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
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsBytes
import io.ktor.http.isSuccess
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long

/**
 * Map data from Wayfare's prebuilt per-country files (tools/geodata, published monthly as the
 * "geodata" release), with [fallback] for places no file covers or when the files are unreachable.
 *
 * The index lists each country's bounding box and files. Only the files a game needs are
 * downloaded (stations, or one region level), once per process; the HTTP client's disk cache
 * keeps them across restarts. A level with many regions (Australia's suburbs) is split into tiles,
 * each with the box around its regions, and only the tiles overlapping the area are downloaded.
 */
public class CatalogGeoData(
    private val http: HttpClient,
    private val fallback: GeoData,
    private val indexUrl: String = DEFAULT_INDEX_URL,
) : GeoData {
    private val json = Json { ignoreUnknownKeys = true }
    private val lock = Mutex()
    private var index: List<Country>? = null

    /**
     * Files downloaded or being downloaded, so callers asking for the same file share one
     * download. Downloads run in [downloads], not in the caller, so one caller giving up (the
     * player changed the area) does not fail the others.
     */
    private val files = mutableMapOf<String, Deferred<JsonObject>>()
    private val downloads = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private data class Layer(
        val kind: String,
        val level: Int?,
        val label: String?,
        val tiles: List<Tile>,
    )

    /** One file of a layer; [southWest] and [northEast] are null for a layer in a single file. */
    private data class Tile(
        val url: String,
        val southWest: LatLon?,
        val northEast: LatLon?,
    ) {
        fun overlaps(area: PlayArea): Boolean = southWest == null || northEast == null || area.boundsOverlap(southWest, northEast)
    }

    private data class Country(
        val code: String,
        val southWest: LatLon,
        val northEast: LatLon,
        val layers: List<Layer>,
    )

    override suspend fun stations(
        area: PlayArea,
        kinds: Set<StationKind>,
    ): List<Station> {
        val countries = countriesFor(area) ?: return fallback.stations(area, kinds)
        val wanted = kinds.sumOf { it.bit }
        val layers = countries.mapNotNull { country -> country.layers.firstOrNull { it.kind == "stations" } }
        val entries = filesOf(layers.flatMap { it.tiles }).flatMap { it["stations"]?.jsonArray.orEmpty() }
        return withContext(Dispatchers.Default) {
            entries
                .mapNotNull { entry ->
                    val fields = entry.jsonArray
                    val position = LatLon(fields[2].jsonPrimitive.long, fields[3].jsonPrimitive.long)
                    val bits = fields[4].jsonPrimitive.int
                    if (bits and wanted == 0 || position !in area) return@mapNotNull null
                    Station(fields[0].jsonPrimitive.content, fields[1].jsonPrimitive.content, position, StationKind.fromBits(bits))
                }.sortedBy { it.name }
        }
    }

    override suspend fun regionLevels(area: PlayArea): List<RegionLevel> {
        val countries = countriesFor(area) ?: return fallback.regionLevels(area)
        return countries
            .flatMap { country -> country.layers.filter { it.kind == "regions" && it.level != null } }
            .map { RegionLevel(it.level!!, it.label ?: "Level ${it.level}") }
            .distinctBy { it.level }
            .sortedBy { it.level }
    }

    override suspend fun regions(
        area: PlayArea,
        level: Int,
    ): List<Region> {
        val countries = countriesFor(area) ?: return fallback.regions(area, level)
        val tiles =
            countries
                .mapNotNull { country -> country.layers.firstOrNull { it.kind == "regions" && it.level == level } }
                .flatMap { layer -> layer.tiles.filter { it.overlaps(area) } }
        val entries = filesOf(tiles).flatMap { it["regions"]?.jsonArray.orEmpty() }
        return withContext(Dispatchers.Default) { entries.mapNotNull { regionIn(it.jsonArray, area) }.sortedBy { it.name } }
    }

    /** Every level at once: each is a separate download, and waiting for them in turn adds up. */
    override suspend fun placesAt(point: LatLon): List<Place> {
        val spot = PlayArea.circle(point, SPOT_METERS)
        countriesFor(spot) ?: return fallback.placesAt(point)
        return coroutineScope {
            regionLevels(spot)
                .map { level -> async { regions(spot, level.level).filter { point in PlayArea(it.rings) }.map { Place(level, it) } } }
                .awaitAll()
                .flatten()
        }
    }

    /** A region of a file, if it overlaps [area]: its box overlaps, and a corner of one lies in the other. */
    private fun regionIn(
        fields: JsonArray,
        area: PlayArea,
    ): Region? {
        val box = fields[2].jsonArray.map { it.jsonPrimitive.long }
        if (!area.boundsOverlap(LatLon(box[0], box[1]), LatLon(box[2], box[3]))) return null
        val rings = fields[3].jsonArray.map { decodeRing(it.jsonArray) }
        val region = Region(fields[0].jsonPrimitive.content, fields[1].jsonPrimitive.content, rings)
        val regionArea = PlayArea(rings)
        val overlaps = rings.flatten().any { it in area } || area.rings.flatten().any { it in regionArea }
        return region.takeIf { overlaps }
    }

    private fun decodeRing(deltas: JsonArray): List<LatLon> {
        var lat = 0L
        var lon = 0L
        return deltas.map { it.jsonPrimitive.long }.chunked(2).map { (dLat, dLon) ->
            lat += dLat
            lon += dLon
            LatLon(lat, lon)
        }
    }

    /** The countries whose box overlaps [area], or null if there are none or the index is unreachable. */
    private suspend fun countriesFor(area: PlayArea): List<Country>? {
        val countries = runCatching { loadIndex() }.getOrNull() ?: return null
        return countries.filter { area.boundsOverlap(it.southWest, it.northEast) }.ifEmpty { null }
    }

    private suspend fun loadIndex(): List<Country> =
        lock.withLock {
            index ?: parseIndex(download(indexUrl)).also { index = it }
        }

    private fun parseIndex(element: JsonElement): List<Country> =
        element.jsonObject["countries"]?.jsonArray.orEmpty().map { entry ->
            val country = entry.jsonObject
            val box = country.getValue("bbox").jsonArray.map { it.jsonPrimitive.long }
            Country(
                code = country.getValue("code").jsonPrimitive.content,
                southWest = LatLon(box[0], box[1]),
                northEast = LatLon(box[2], box[3]),
                layers =
                    country["layers"]?.jsonArray.orEmpty().map { layer ->
                        val fields = layer.jsonObject
                        Layer(
                            kind = fields.getValue("layer").jsonPrimitive.content,
                            level = fields["level"]?.jsonPrimitive?.int,
                            label = fields["label"]?.jsonPrimitive?.content,
                            tiles = tilesOf(fields),
                        )
                    },
            )
        }

    /** A layer's files: its "tiles", or the single "url" of a layer that was small enough. */
    private fun tilesOf(layer: JsonObject): List<Tile> {
        val tiles = layer["tiles"]?.jsonArray
        if (tiles == null) return listOf(Tile(layer.getValue("url").jsonPrimitive.content, null, null))
        return tiles.map { entry ->
            val tile = entry.jsonObject
            val box = tile.getValue("bbox").jsonArray.map { it.jsonPrimitive.long }
            Tile(tile.getValue("url").jsonPrimitive.content, LatLon(box[0], box[1]), LatLon(box[2], box[3]))
        }
    }

    /** The files of [tiles], downloaded side by side. */
    private suspend fun filesOf(tiles: List<Tile>): List<JsonObject> = tiles.map { file(it.url) }.awaitAll()

    private suspend fun file(url: String): Deferred<JsonObject> =
        lock.withLock {
            files[url] ?: downloads
                .async {
                    try {
                        download(url).jsonObject
                    } catch (
                        @Suppress("TooGenericExceptionCaught") e: Exception,
                    ) {
                        // Forget the failure, so the next attempt downloads again.
                        lock.withLock { files.remove(url) }
                        throw e
                    }
                }.also { files[url] = it }
        }

    private suspend fun download(url: String): JsonElement {
        val response = http.get(url)
        if (!response.status.isSuccess()) throw GeoDataException("map data download failed: ${response.status.value}")
        val bytes = response.bodyAsBytes()
        val text = if (url.endsWith(".gz")) gunzip(bytes).decodeToString() else bytes.decodeToString()
        return json.parseToJsonElement(text)
    }

    public companion object {
        private const val SPOT_METERS = 50L

        /** Published by .github/workflows/geodata.yml. */
        public const val DEFAULT_INDEX_URL: String = "https://github.com/Letsmoe/wayfare/releases/download/geodata/index.json"
    }
}

/** gzip decompression; platform code, because Kotlin's common library has none. */
internal expect fun gunzip(data: ByteArray): ByteArray
