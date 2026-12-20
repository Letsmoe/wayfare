package dev.letsmoe.wayfare.ui.map

import androidx.compose.ui.graphics.Color
import dev.letsmoe.wayfare.session.model.LatLon
import kotlin.math.roundToLong

/** An area drawn on the map: outline rings combined by the even-odd rule, filled with a see-through [color]. */
data class MapShape(
    val id: String,
    val rings: List<List<LatLon>>,
    val color: Color,
    val label: String? = null,
)

/** How a [MapPoint] is drawn. */
enum class PointStyle {
    /** A game marker, such as a station or a place to reach. */
    Marker,

    /** A small marker without a label, for hundreds of stations at once. */
    Dot,

    /** Another player. */
    Person,

    /** This phone. */
    Me,
}

data class MapPoint(
    val position: LatLon,
    val color: Color,
    val label: String? = null,
    val style: PointStyle = PointStyle.Marker,
)

/** An axis-aligned box in degrees. */
data class MapBounds(
    val south: Double,
    val west: Double,
    val north: Double,
    val east: Double,
)

/**
 * Everything to draw on a map, in plain data. [GameMap] is the only code that turns it into
 * MapLibre calls, so the map library can be swapped without touching the rest of the app.
 */
data class MapScene(
    val shapes: List<MapShape> = emptyList(),
    val points: List<MapPoint> = emptyList(),
) {
    val isEmpty: Boolean get() = shapes.isEmpty() && points.isEmpty()

    /** The box around everything in the scene, or null for an empty scene. */
    fun bounds(): MapBounds? {
        val all = shapes.flatMap { shape -> shape.rings.flatten() } + points.map { it.position }
        if (all.isEmpty()) return null
        return MapBounds(
            south = all.minOf { it.latitude },
            west = all.minOf { it.longitude },
            north = all.maxOf { it.latitude },
            east = all.maxOf { it.longitude },
        )
    }
}

/** A point in degrees as the app's microdegree [LatLon]. */
fun latLonOf(
    latitude: Double,
    longitude: Double,
): LatLon = LatLon((latitude * MICRO).roundToLong(), (longitude * MICRO).roundToLong())

private const val MICRO = 1e6

/** The smallest box worth fitting the camera to: a single point must not zoom to the maximum. */
private const val MIN_SPAN_DEGREES = 0.004

/** [this] grown to at least [MIN_SPAN_DEGREES] on both axes, around its centre. */
fun MapBounds.atLeastCityBlock(): MapBounds {
    val latGrow = maxOf(0.0, MIN_SPAN_DEGREES - (north - south)) / 2
    val lonGrow = maxOf(0.0, MIN_SPAN_DEGREES - (east - west)) / 2
    return MapBounds(south - latGrow, west - lonGrow, north + latGrow, east + lonGrow)
}
