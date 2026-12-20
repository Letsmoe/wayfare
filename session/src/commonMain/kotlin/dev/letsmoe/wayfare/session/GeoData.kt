package dev.letsmoe.wayfare.session

import dev.letsmoe.wayfare.session.geodata.simplify
import dev.letsmoe.wayfare.session.model.LatLon
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToLong
import kotlin.math.sin

/**
 * Where a game is played: one or more rings combined by the even-odd rule, so an area can have
 * holes (a lake) or several parts (two islands). A circle is just one ring.
 */
public data class PlayArea(
    val rings: List<List<LatLon>>,
) {
    init {
        require(rings.isNotEmpty() && rings.all { it.size >= 3 }) { "a play area needs at least one ring of three points" }
    }

    /** South-west and north-east corners. */
    public val bounds: Pair<LatLon, LatLon>
        get() {
            val points = rings.flatten()
            return LatLon(points.minOf { it.latE6 }, points.minOf { it.lonE6 }) to
                LatLon(points.maxOf { it.latE6 }, points.maxOf { it.lonE6 })
        }

    /** The middle of the bounds; used for the distance scale and to centre maps. */
    public val center: LatLon
        get() {
            val (southWest, northEast) = bounds
            return LatLon((southWest.latE6 + northEast.latE6) / 2, (southWest.lonE6 + northEast.lonE6) / 2)
        }

    /** The bounds' diagonal in meters: how big the game is. */
    public val spanMeters: Long
        get() {
            val (southWest, northEast) = bounds
            val dy = (northEast.latE6 - southWest.latE6) * METERS_PER_E6
            val dx = (northEast.lonE6 - southWest.lonE6) * METERS_PER_E6 * cos(center.latitude * PI / 180)
            return kotlin.math.sqrt(dx * dx + dy * dy).roundToLong()
        }

    public operator fun contains(point: LatLon): Boolean = rings.count { ringContains(it, point) } % 2 == 1

    /** Whether a box (south-west, north-east) overlaps this area's bounds. */
    public fun boundsOverlap(
        southWest: LatLon,
        northEast: LatLon,
    ): Boolean {
        val (mySouthWest, myNorthEast) = bounds
        return southWest.latE6 <= myNorthEast.latE6 && northEast.latE6 >= mySouthWest.latE6 &&
            southWest.lonE6 <= myNorthEast.lonE6 && northEast.lonE6 >= mySouthWest.lonE6
    }

    public companion object {
        private const val METERS_PER_E6 = 0.111195
        private const val CIRCLE_POINTS = 48
        private const val SIMPLIFY_FRACTION = 2_000.0
        private const val MIN_TOLERANCE_METERS = 5.0

        /**
         * The outline of [region] as a play area, with detail below about 1/2000 of its size
         * dropped: a state's border does not need every bend of its rivers, and the area goes into
         * the game's definition, which every phone receives.
         */
        public fun of(region: Region): PlayArea {
            val full = PlayArea(region.rings)
            val tolerance = maxOf(MIN_TOLERANCE_METERS, full.spanMeters / SIMPLIFY_FRACTION)
            val rings = region.rings.map { simplify(it + it.first(), tolerance).dropLast(1) }.filter { it.size >= 3 }
            return if (rings.isEmpty()) full else PlayArea(rings)
        }

        /** A circle around [center], as a 48-sided ring. */
        public fun circle(
            center: LatLon,
            radiusMeters: Long,
        ): PlayArea {
            val metersPerDegreeLon = 111_195.0 * cos(center.latitude * PI / 180)
            val ring =
                (0 until CIRCLE_POINTS).map { i ->
                    val angle = 2 * PI * i / CIRCLE_POINTS
                    val lat = center.latitude + radiusMeters * cos(angle) / 111_195.0
                    val lon = center.longitude + radiusMeters * sin(angle) / metersPerDegreeLon
                    LatLon((lat * 1e6).roundToLong(), (lon * 1e6).roundToLong())
                }
            return PlayArea(listOf(ring))
        }

        internal fun ringContains(
            ring: List<LatLon>,
            point: LatLon,
        ): Boolean {
            var inside = false
            var j = ring.size - 1
            for (i in ring.indices) {
                val a = ring[i]
                val b = ring[j]
                if ((a.latE6 > point.latE6) != (b.latE6 > point.latE6)) {
                    val crossLon = a.lonE6 + (b.lonE6 - a.lonE6).toDouble() * (point.latE6 - a.latE6) / (b.latE6 - a.latE6)
                    if (point.lonE6 < crossLon) inside = !inside
                }
                j = i
            }
            return inside
        }
    }
}

/** Kinds of transit a station serves. */
public enum class StationKind(
    /** The bit in the published map data (tools/geodata/build.py). */
    public val bit: Int,
) {
    Rail(1),
    Subway(2),
    LightRail(4),
    Tram(8),
    ;

    public companion object {
        public fun fromBits(bits: Int): Set<StationKind> = entries.filter { bits and it.bit != 0 }.toSet()

        /**
         * Which stations make good hiding spots for a game of this size: in a city every stop
         * counts; across a region or country only mainline stations, or there would be thousands.
         */
        public fun suggestedFor(area: PlayArea): Set<StationKind> = if (area.spanMeters > CITY_SPAN_METERS) setOf(Rail) else entries.toSet()

        private const val CITY_SPAN_METERS = 60_000L
    }
}

/** A transit station, a possible hiding zone centre. */
public data class Station(
    val id: String,
    val name: String,
    val position: LatLon,
    val kinds: Set<StationKind> = setOf(StationKind.Rail),
)

/** A named region with its outline rings (even-odd), such as a state or a city district. */
public data class Region(
    val id: String,
    val name: String,
    val rings: List<List<LatLon>>,
)

/** An administrative level that has regions in an area, such as "States" (OSM admin level 4). */
public data class RegionLevel(
    val level: Int,
    val label: String,
)

/** A region a point lies in, with its level: "Kreuzberg, a city district". */
public data class Place(
    val level: RegionLevel,
    val region: Region,
)

/** Where map data for a new game comes from. */
public interface GeoData {
    /** Stations inside [area] that serve any of [kinds]. */
    public suspend fun stations(
        area: PlayArea,
        kinds: Set<StationKind>,
    ): List<Station>

    /** The region levels offered for [area], coarsest first. */
    public suspend fun regionLevels(area: PlayArea): List<RegionLevel>

    /** Regions of [level] that overlap [area]. */
    public suspend fun regions(
        area: PlayArea,
        level: Int,
    ): List<Region>

    /**
     * The regions [point] lies in, coarsest first: its state, district, city and so on, the
     * ready-made play areas around a player. Sources that can answer this more cheaply than
     * fetching every level around the point override it.
     */
    public suspend fun placesAt(point: LatLon): List<Place> {
        // A few metres around the point: the regions overlapping it are those the point lies in.
        val spot = PlayArea.circle(point, 50)
        return regionLevels(spot).flatMap { level ->
            regions(spot, level.level).filter { point in PlayArea(it.rings) }.map { Place(level, it) }
        }
    }
}
