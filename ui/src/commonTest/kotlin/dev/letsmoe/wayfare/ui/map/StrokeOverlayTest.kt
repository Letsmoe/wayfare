package dev.letsmoe.wayfare.ui.map

import androidx.compose.ui.geometry.Offset
import org.maplibre.spatialk.geojson.Position
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class StrokeOverlayTest {
    // A north-up view of Berlin: far is the top edge, near the bottom one.
    private fun at(fraction: Offset) =
        positionAt(
            farLeft = Position(13.3, 52.6),
            farRight = Position(13.5, 52.6),
            nearLeft = Position(13.3, 52.4),
            nearRight = Position(13.5, 52.4),
            fraction = fraction,
        )

    @Test
    fun theCornersOfTheScreenAreTheCornersOfTheRegion() {
        assertEquals(latLonOf(52.6, 13.3), at(Offset(0f, 0f)))
        assertEquals(latLonOf(52.4, 13.5), at(Offset(1f, 1f)))
    }

    @Test
    fun theMiddleOfTheScreenIsMidwayInMercatorNotInDegrees() {
        val middle = at(Offset(0.5f, 0.5f))
        assertEquals(13_400_000L, middle.lonE6)
        // Mercator stretches the north, so the screen's middle lies a little north of 52.5 degrees.
        assertTrue(middle.latE6 in 52_500_001L..52_502_000L, "was ${middle.latE6}")
    }

    private val center = Position(13.4, 52.5)

    private fun project(fraction: Offset) = at(fraction)

    @Test
    fun twoFingersDraggingRightMoveTheViewWest() {
        val (moved, zoom) = FingerMove(Offset(0.5f, 0.5f), Offset(0.75f, 0.5f), 1f).apply(center, 12.0, ::project)
        // A quarter of the 0.2 degree wide view.
        assertEquals(13.35, moved.longitude, 1e-6)
        assertEquals(52.5, moved.latitude, 1e-6)
        assertEquals(12.0, zoom, 1e-9)
    }

    @Test
    fun spreadingTwoFingersZoomsInAroundThem() {
        val (moved, zoom) = FingerMove(Offset(1f, 0.5f), Offset(1f, 0.5f), 2f).apply(center, 12.0, ::project)
        assertEquals(13.0, zoom, 1e-9)
        // The point under the fingers (the right edge, 13.5) stays put: the centre halves its distance to it.
        assertEquals(13.45, moved.longitude, 1e-6)
    }

    @Test
    fun aJitteryLineIsThinnedToItsCorners() {
        val jittery =
            (0..50).map { Offset(it.toFloat() * 4, if (it % 2 == 0) 0f else 1f) } +
                (1..50).map { Offset(200f + if (it % 2 == 0) 0f else 1f, it.toFloat() * 4) }
        val thinned = simplifyScreen(jittery, tolerance = 3f)
        assertEquals(3, thinned.size, "$thinned")
        assertTrue(abs(thinned[1].x - 200f) <= 1f && abs(thinned[1].y) <= 1f, "the corner is kept")
    }
}
