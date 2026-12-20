package dev.letsmoe.wayfare.session

import dev.letsmoe.wayfare.engine.Value
import dev.letsmoe.wayfare.engine.valueOf
import dev.letsmoe.wayfare.games.BuiltInGames
import dev.letsmoe.wayfare.session.geodata.simplify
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
    private const val RACE_FINISH_RADIUS_METERS = 300L
    private const val RACE_MINUTES = 420L
    private const val SIMPLIFY_FRACTION = 2_000.0
    private const val MIN_TOLERANCE_METERS = 5.0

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

    /**
     * The parameters of Race (see `games/.../lua/race`): [zones] teams unlock one by one (each a
     * region, possibly the union of several: rings of non-overlapping parts combine under the
     * even-odd rule), the zone [finishZone] (a zone id) whose challenge must be done before
     * arriving within [finishRadiusMeters] of [finish], and an optional [start] marker. [deck] names a
     * challenge deck of the game ("general" or "brisbane", see [raceDecks]).
     */
    public fun race(
        zones: List<Region>,
        finishZone: String,
        finish: LatLon,
        finishRadiusMeters: Long = RACE_FINISH_RADIUS_METERS,
        start: LatLon? = null,
        startName: String? = null,
        finishName: String? = null,
        durationMinutes: Long = RACE_MINUTES,
        deck: String = raceDecks.first(),
    ): Value.Table {
        require(zones.size >= 2) { "a race needs at least two zones" }
        require(zones.any { it.id == finishZone }) { "the finish zone $finishZone is not one of the zones" }
        require(deck in raceDecks) { "unknown challenge deck $deck" }
        val simplified = simplifiedZones(zones)
        return params(
            "zones" to simplified.map(::regionValue),
            "finish_zone" to finishZone,
            "finish" to
                mapOf("lat" to finish.latE6, "lon" to finish.lonE6, "radius_m" to finishRadiusMeters, "name" to (finishName ?: "Finish")),
            "start" to start?.let { mapOf("lat" to it.latE6, "lon" to it.lonE6, "name" to (startName ?: "Start")) },
            "duration_ms" to durationMinutes * MINUTE,
            "deck" to deck,
            "geo_scale" to geoScale(PlayArea(simplified.flatMap { it.rings }).center),
        )
    }

    /** The challenge decks Race ships with, the default first. */
    public val raceDecks: List<String> = listOf("general", "brisbane")

    /**
     * [zones] with detail below about 1/2000 of their total size dropped, like [PlayArea.of]: the
     * outlines of a few dozen suburbs go into the game's definition, which every phone receives.
     */
    private fun simplifiedZones(zones: List<Region>): List<Region> {
        val span = PlayArea(zones.flatMap { it.rings }).spanMeters
        val tolerance = maxOf(MIN_TOLERANCE_METERS, span / SIMPLIFY_FRACTION)
        return zones.map { zone ->
            val rings = zone.rings.map { ring -> simplify(ring + ring.first(), tolerance).dropLast(1) }.filter { it.size >= 3 }
            zone.copy(rings = rings.ifEmpty { zone.rings })
        }
    }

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
