package dev.letsmoe.wayfare.session

import dev.letsmoe.wayfare.engine.Value
import dev.letsmoe.wayfare.engine.valueOf
import dev.letsmoe.wayfare.games.BuiltInGames
import dev.letsmoe.wayfare.session.model.LatLon
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToLong
import kotlin.math.sin

/** A transit station, a possible hiding zone centre. */
public data class Station(
    val id: String,
    val name: String,
    val position: LatLon,
)

/** A named region with its outline rings (even-odd), such as a city district. */
public data class Region(
    val id: String,
    val name: String,
    val rings: List<List<LatLon>>,
)

/** Where map data for a new game comes from; implemented with OpenStreetMap's Overpass API. */
public interface GeoData {
    public suspend fun stations(
        center: LatLon,
        radiusMeters: Long,
    ): List<Station>

    /** Administrative areas at OSM [adminLevel] (9 or 10 for city districts) around [center]. */
    public suspend fun regions(
        center: LatLon,
        radiusMeters: Long,
        adminLevel: Int,
    ): List<Region>
}

/**
 * Builds the parameters of the built-in games. Floating-point work happens here, once, on the
 * creator's phone; the results go into the game as integers so every phone shares them.
 */
public object GameSetup {
    private const val MINUTE = 60_000L
    private const val CIRCLE_POINTS = 48

    public fun hideAndSeek(
        center: LatLon,
        radiusMeters: Long,
        stations: List<Station>,
        districts: List<Region> = emptyList(),
        zoneRadiusMeters: Long = 500,
        hidingMinutes: Long = 30,
        maxSeekMinutes: Long = 180,
    ): Value.Table =
        params(
            "stations" to stations.map { mapOf("id" to it.id, "name" to it.name, "lat" to it.position.latE6, "lon" to it.position.lonE6) },
            "play_area" to mapOf("rings" to listOf(circle(center, radiusMeters).map(::point))),
            "districts" to districts.takeIf { it.isNotEmpty() }?.map(::regionValue),
            "zone_radius_m" to zoneRadiusMeters,
            "hiding_ms" to hidingMinutes * MINUTE,
            "max_seek_ms" to maxSeekMinutes * MINUTE,
            "geo_scale" to geoScale(center),
        )

    public fun claimTheMap(
        center: LatLon,
        regions: List<Region>,
        durationMinutes: Long = 240,
    ): Value.Table =
        params(
            "regions" to regions.map(::regionValue),
            "duration_ms" to durationMinutes * MINUTE,
            "geo_scale" to geoScale(center),
        )

    public fun bingo(
        center: LatLon?,
        size: Int = 5,
        durationMinutes: Long = 180,
    ): Value.Table =
        params(
            "size" to size,
            "duration_ms" to durationMinutes * MINUTE,
            "geo_scale" to center?.let(::geoScale),
        )

    public val gameTypes: List<String> = BuiltInGames.all.map { it.id }

    /** cos(latitude) * 65536: the longitude scale the integer geometry in `stdlib/geo` uses. */
    public fun geoScale(center: LatLon): Long = (cos(center.latitude * PI / 180) * 65536).roundToLong()

    /** A polygon approximating a circle, for the play area outline. */
    public fun circle(
        center: LatLon,
        radiusMeters: Long,
    ): List<LatLon> {
        val metersPerDegreeLat = 111_195.0
        val metersPerDegreeLon = metersPerDegreeLat * cos(center.latitude * PI / 180)
        return (0 until CIRCLE_POINTS).map { i ->
            val angle = 2 * PI * i / CIRCLE_POINTS
            val lat = center.latitude + radiusMeters * cos(angle) / metersPerDegreeLat
            val lon = center.longitude + radiusMeters * sin(angle) / metersPerDegreeLon
            LatLon((lat * 1e6).roundToLong(), (lon * 1e6).roundToLong())
        }
    }

    private fun point(p: LatLon): Map<String, Long> = mapOf("lat" to p.latE6, "lon" to p.lonE6)

    private fun regionValue(region: Region): Map<String, Any> =
        mapOf("id" to region.id, "name" to region.name, "rings" to region.rings.map { ring -> ring.map(::point) })

    private fun params(vararg entries: Pair<String, Any?>): Value.Table =
        valueOf(entries.filter { it.second != null }.toMap()) as Value.Table
}
