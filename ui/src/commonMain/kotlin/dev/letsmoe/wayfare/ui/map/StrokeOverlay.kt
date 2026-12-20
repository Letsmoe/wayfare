package dev.letsmoe.wayfare.ui.map

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import dev.letsmoe.wayfare.session.model.LatLon
import dev.letsmoe.wayfare.ui.theme.Accent
import org.maplibre.compose.camera.CameraPosition
import org.maplibre.compose.util.VisibleRegion
import org.maplibre.spatialk.geojson.Position
import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.tan

/** Points of a stroke closer together than this (in dp) add nothing but size. */
private const val MIN_STEP_DP = 6f

/** How far (in dp) the thinned line may stray from what the finger drew. */
private const val TOLERANCE_DP = 3f

/**
 * Lets a player outline an area freehand: one finger draws a line, two fingers move and zoom the
 * map. While the finger moves the line is drawn in screen space; when it lifts, the line is thinned
 * (see [simplifyScreen]), turned into positions with [toPosition] and passed to [onStroke]. Once a
 * second finger touches, that touch is a map move to its end and draws nothing.
 *
 * @param toPosition the map position at a fraction of the map's width and height (0..1 each).
 * @param onMove two fingers moved: their centre went from one fraction of the map to another, and
 *   their spread grew by a factor.
 */
@Composable
internal fun StrokeOverlay(
    toPosition: (Offset) -> LatLon?,
    onStroke: (List<LatLon>) -> Unit,
    onMove: (from: Offset, to: Offset, zoom: Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val points = remember { mutableStateListOf<Offset>() }
    val currentToPosition = rememberUpdatedState(toPosition)
    val currentOnStroke = rememberUpdatedState(onStroke)
    val currentOnMove = rememberUpdatedState(onMove)
    Canvas(
        modifier.fillMaxSize().pointerInput(Unit) {
            val minStep = MIN_STEP_DP.dp.toPx()
            val tolerance = TOLERANCE_DP.dp.toPx()
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                points.clear()
                points += down.position
                var drawing = true
                do {
                    val event = awaitPointerEvent()
                    val pressed = event.changes.count { it.pressed }
                    val width = size.width.toFloat()
                    val height = size.height.toFloat()
                    if (pressed >= 2) {
                        drawing = false
                        points.clear()
                        val from = event.calculateCentroid(useCurrent = false)
                        val to = event.calculateCentroid(useCurrent = true)
                        if (from != Offset.Unspecified && to != Offset.Unspecified) {
                            currentOnMove.value(
                                Offset(from.x / width, from.y / height),
                                Offset(to.x / width, to.y / height),
                                event.calculateZoom(),
                            )
                        }
                    } else if (drawing && pressed == 1) {
                        val position = event.changes.first { it.pressed }.position
                        if ((position - points.last()).getDistance() >= minStep) points += position
                    }
                    event.changes.forEach { it.consume() }
                } while (event.changes.any { it.pressed })
                if (drawing && points.size >= 2) {
                    val width = size.width.toFloat()
                    val height = size.height.toFloat()
                    val line =
                        simplifyScreen(points.toList(), tolerance).mapNotNull { point ->
                            currentToPosition.value(Offset(point.x / width, point.y / height))
                        }
                    currentOnStroke.value(line)
                }
                points.clear()
            }
        },
    ) {
        if (points.size < 2) return@Canvas
        val path = Path()
        path.moveTo(points.first().x, points.first().y)
        points.drop(1).forEach { path.lineTo(it.x, it.y) }
        drawPath(path, Accent, style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

/**
 * The camera after two fingers moved from [from] to [to] (fractions of the map) and spread by
 * the factor [spread]: the map point that was under the fingers' centre stays under it, like the map's own
 * gestures. Worked out in Web Mercator through [project], which maps a screen fraction to a position
 * under the current camera.
 */
internal fun CameraPosition.movedByFingers(
    from: Offset,
    to: Offset,
    spread: Float,
    project: (Offset) -> LatLon,
): CameraPosition {
    val (newCenter, newZoom) = FingerMove(from, to, spread).apply(center, zoom, project)
    return copy(center = newCenter, zoom = newZoom, bearing = bearing, pitch = pitch, padding = padding)
}

/** A two-finger move, kept apart from MapLibre's camera type so it can be tested on any JVM. */
internal data class FingerMove(
    val from: Offset,
    val to: Offset,
    val spread: Float,
) {
    /** The new centre and zoom of a camera at [center] and [zoom]. */
    fun apply(
        center: Position,
        zoom: Double,
        project: (Offset) -> LatLon,
    ): Pair<Position, Double> {
        if (spread <= 0f) return center to zoom
        val anchor = project(from)
        val landing = project(to)
        val anchorX = anchor.longitude
        val anchorY = mercatorY(anchor.latitude)
        // Zooming by [spread] around the anchor brings the centre closer to it by that factor...
        val zoomedX = anchorX + (center.longitude - anchorX) / spread
        val zoomedY = anchorY + (mercatorY(center.latitude) - anchorY) / spread
        // ...and the fingers' travel moves the map the other way, at the new scale.
        val x = zoomedX - (landing.longitude - anchorX) / spread
        val y = zoomedY - (mercatorY(landing.latitude) - anchorY) / spread
        // Each doubling of the spread is one zoom level.
        return Position(x, latitudeOf(y)) to zoom + ln(spread.toDouble()) / ln(2.0)
    }
}

/**
 * The map position at [fraction] of the visible map's width and height, from the four corners of
 * the visible region. Interpolating in Web Mercator is exact for a map that is not tilted, however
 * it is rotated, which is all a player drawing an area needs.
 */
internal fun VisibleRegion.positionAt(fraction: Offset): LatLon = positionAt(farLeft, farRight, nearLeft, nearRight, fraction)

/** [VisibleRegion.positionAt] on the region's corners: top left, top right, bottom left, bottom right. */
internal fun positionAt(
    farLeft: Position,
    farRight: Position,
    nearLeft: Position,
    nearRight: Position,
    fraction: Offset,
): LatLon {
    fun lerp(
        a: Double,
        b: Double,
        t: Float,
    ) = a + (b - a) * t

    val topX = lerp(farLeft.longitude, farRight.longitude, fraction.x)
    val topY = lerp(mercatorY(farLeft.latitude), mercatorY(farRight.latitude), fraction.x)
    val bottomX = lerp(nearLeft.longitude, nearRight.longitude, fraction.x)
    val bottomY = lerp(mercatorY(nearLeft.latitude), mercatorY(nearRight.latitude), fraction.x)
    return latLonOf(latitudeOf(lerp(topY, bottomY, fraction.y)), lerp(topX, bottomX, fraction.y))
}

private fun mercatorY(latitude: Double): Double = ln(tan(PI / 4 + latitude * PI / 360))

private fun latitudeOf(mercatorY: Double): Double = (2 * atan(exp(mercatorY)) - PI / 2) * 180 / PI

/** Douglas-Peucker on screen points: keeps the corners of a hand-drawn line, drops the jitter. */
internal fun simplifyScreen(
    points: List<Offset>,
    tolerance: Float,
): List<Offset> {
    if (points.size < 3) return points
    val keep = BooleanArray(points.size)
    keep[0] = true
    keep[points.lastIndex] = true
    val stack = ArrayDeque<Pair<Int, Int>>()
    stack.addLast(0 to points.lastIndex)
    while (stack.isNotEmpty()) {
        val (start, end) = stack.removeLast()
        var farthest = -1
        var farthestDistance = tolerance
        for (i in start + 1 until end) {
            val d = distanceToSegment(points[i], points[start], points[end])
            if (d > farthestDistance) {
                farthest = i
                farthestDistance = d
            }
        }
        if (farthest >= 0) {
            keep[farthest] = true
            stack.addLast(start to farthest)
            stack.addLast(farthest to end)
        }
    }
    return points.filterIndexed { i, _ -> keep[i] }
}

private fun distanceToSegment(
    p: Offset,
    a: Offset,
    b: Offset,
): Float {
    val d = b - a
    val lengthSquared = d.x * d.x + d.y * d.y
    val t = if (lengthSquared == 0f) 0f else (((p.x - a.x) * d.x + (p.y - a.y) * d.y) / lengthSquared).coerceIn(0f, 1f)
    return hypot(a.x + t * d.x - p.x, a.y + t * d.y - p.y)
}
