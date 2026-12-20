package dev.letsmoe.wayfare.session

import dev.letsmoe.wayfare.engine.Value
import dev.letsmoe.wayfare.engine.valueOf
import dev.letsmoe.wayfare.games.BuiltInGames
import dev.letsmoe.wayfare.session.model.LatLon
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToLong

/**
 * Builds the parameters of the built-in games. Floating-point work happens here, once, on the
 * creator's phone; the results go into the game as integers so every phone shares them.
 */
public object GameSetup {
    private const val MINUTE = 60_000L

    public fun hideAndSeek(
        area: PlayArea,
        stations: List<Station>,
        districts: List<Region> = emptyList(),
        zoneRadiusMeters: Long = 500,
        hidingMinutes: Long = 30,
        maxSeekMinutes: Long = 180,
    ): Value.Table =
        params(
            "stations" to stations.map { mapOf("id" to it.id, "name" to it.name, "lat" to it.position.latE6, "lon" to it.position.lonE6) },
            "play_area" to mapOf("rings" to area.rings.map { ring -> ring.map(::point) }),
            "districts" to districts.takeIf { it.isNotEmpty() }?.map(::regionValue),
            "zone_radius_m" to zoneRadiusMeters,
            "hiding_ms" to hidingMinutes * MINUTE,
            "max_seek_ms" to maxSeekMinutes * MINUTE,
            "geo_scale" to geoScale(area.center),
        )

    public fun claimTheMap(
        area: PlayArea,
        regions: List<Region>,
        durationMinutes: Long = 240,
    ): Value.Table =
        params(
            "regions" to regions.map(::regionValue),
            "play_area" to mapOf("rings" to area.rings.map { ring -> ring.map(::point) }),
            "duration_ms" to durationMinutes * MINUTE,
            "geo_scale" to geoScale(area.center),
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

    private fun point(p: LatLon): Map<String, Long> = mapOf("lat" to p.latE6, "lon" to p.lonE6)

    private fun regionValue(region: Region): Map<String, Any> =
        mapOf("id" to region.id, "name" to region.name, "rings" to region.rings.map { ring -> ring.map(::point) })

    private fun params(vararg entries: Pair<String, Any?>): Value.Table =
        valueOf(entries.filter { it.second != null }.toMap()) as Value.Table
}
