package dev.letsmoe.wayfare.session.geodata

import dev.letsmoe.wayfare.session.model.LatLon
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sqrt

/**
 * Douglas-Peucker simplification of a ring, measured in meters in a local flat projection.
 * Region outlines from OpenStreetMap carry far more detail than a game needs; simplifying them
 * keeps the game definition small enough for a few relay events.
 */
internal fun simplify(
    ring: List<LatLon>,
    toleranceMeters: Double,
): List<LatLon> {
    if (ring.size < 4) return ring
    val metersPerDegreeLat = 111_195.0
    val metersPerDegreeLon = metersPerDegreeLat * cos(ring.first().latitude * PI / 180)
    val xs = ring.map { it.longitude * metersPerDegreeLon }
    val ys = ring.map { it.latitude * metersPerDegreeLat }
    val keep = BooleanArray(ring.size)
    keep[0] = true
    keep[ring.size - 1] = true
    val stack = ArrayDeque<Pair<Int, Int>>()
    stack.addLast(0 to ring.size - 1)
    while (stack.isNotEmpty()) {
        val (start, end) = stack.removeLast()
        var farthest = -1
        var farthestDistance = toleranceMeters
        for (i in start + 1 until end) {
            val d = distanceToSegment(xs[i], ys[i], xs[start], ys[start], xs[end], ys[end])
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
    return ring.filterIndexed { i, _ -> keep[i] }
}

private fun distanceToSegment(
    px: Double,
    py: Double,
    ax: Double,
    ay: Double,
    bx: Double,
    by: Double,
): Double {
    val dx = bx - ax
    val dy = by - ay
    val lengthSquared = dx * dx + dy * dy
    val t = if (lengthSquared == 0.0) 0.0 else (((px - ax) * dx + (py - ay) * dy) / lengthSquared).coerceIn(0.0, 1.0)
    val cx = ax + t * dx - px
    val cy = ay + t * dy - py
    return sqrt(cx * cx + cy * cy)
}

/**
 * Joins way segments into closed rings by matching their end points, as OpenStreetMap stores a
 * boundary as many ways in arbitrary order and direction. Segments that never close are dropped.
 */
internal fun assembleRings(segments: List<List<LatLon>>): List<List<LatLon>> {
    val open = segments.filter { it.size >= 2 }.toMutableList()
    val rings = mutableListOf<List<LatLon>>()
    while (open.isNotEmpty()) {
        val ring = open.removeAt(0).toMutableList()
        var extended = true
        while (ring.first() != ring.last() && extended) {
            extended = false
            val index = open.indexOfFirst { it.first() == ring.last() || it.last() == ring.last() }
            if (index >= 0) {
                val next = open.removeAt(index)
                ring += (if (next.first() == ring.last()) next else next.reversed()).drop(1)
                extended = true
            }
        }
        if (ring.size >= 4 && ring.first() == ring.last()) rings += ring.dropLast(1)
    }
    return rings
}
