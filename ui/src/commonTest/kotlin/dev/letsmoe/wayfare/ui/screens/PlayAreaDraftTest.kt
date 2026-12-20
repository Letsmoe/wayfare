package dev.letsmoe.wayfare.ui.screens

import dev.letsmoe.wayfare.session.Place
import dev.letsmoe.wayfare.session.Region
import dev.letsmoe.wayfare.session.RegionLevel
import dev.letsmoe.wayfare.session.model.LatLon
import dev.letsmoe.wayfare.ui.preview.PreviewCenter
import dev.letsmoe.wayfare.ui.screens.newgame.AreaMode
import dev.letsmoe.wayfare.ui.screens.newgame.ChosenPlace
import dev.letsmoe.wayfare.ui.screens.newgame.Outline
import dev.letsmoe.wayfare.ui.screens.newgame.PlayAreaDraft
import dev.letsmoe.wayfare.ui.screens.newgame.RadiusKm
import dev.letsmoe.wayfare.ui.screens.newgame.StepScale
import dev.letsmoe.wayfare.ui.screens.newgame.ZoneRadiusMeters
import dev.letsmoe.wayfare.ui.screens.newgame.outlineScene
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private fun corner(
    dLat: Long,
    dLon: Long,
) = LatLon(PreviewCenter.latE6 + dLat, PreviewCenter.lonE6 + dLon)

private val triangle = listOf(corner(0, 0), corner(0, 10_000), corner(10_000, 0))

class StepScaleTest {
    @Test
    fun theRadiusStepsKeepCitySizesEasyToPick() {
        assertEquals(listOf(1, 2, 3, 5, 8, 10, 15, 20, 30, 50, 75, 100, 150, 200, 300, 500), RadiusKm.values)
        assertEquals(1, RadiusKm.valueAt(0))
        assertEquals(500, RadiusKm.valueAt(RadiusKm.lastIndex))
    }

    @Test
    fun indicesOutsideTheScaleAreClamped() {
        assertEquals(1, RadiusKm.valueAt(-3))
        assertEquals(500, RadiusKm.valueAt(99))
    }

    @Test
    fun theNearestStepIsFoundForAnyValue() {
        assertEquals(3, RadiusKm.indexOfNearest(5))
        assertEquals(0, RadiusKm.indexOfNearest(0))
        assertEquals(RadiusKm.lastIndex, RadiusKm.indexOfNearest(10_000))
        assertEquals(RadiusKm.values.indexOf(8), RadiusKm.indexOfNearest(9), "9 is as close to 8 as to 10: the smaller wins")
        assertEquals(ZoneRadiusMeters.values.indexOf(500), ZoneRadiusMeters.indexOfNearest(500))
        assertEquals(5_000, ZoneRadiusMeters.values.last(), "zones go up to 5 km for large games")
    }

    @Test
    fun stepsMustAscend() {
        assertFailsWith<IllegalArgumentException> { StepScale(listOf(1, 3, 2)) }
        assertFailsWith<IllegalArgumentException> { StepScale(emptyList()) }
    }
}

class OutlineTest {
    @Test
    fun anOutlineNeedsThreeCorners() {
        assertFalse(Outline(triangle.take(2)).isComplete)
        assertNull(Outline(triangle.take(2)).area)
        assertTrue(Outline(triangle).isComplete)
        assertEquals(listOf(triangle), Outline(triangle).area?.rings)
    }

    @Test
    fun theSceneFillsTheShapeOnlyOnceItEnclosesAnArea() {
        assertTrue(outlineScene(Outline(triangle.take(2))).shapes.isEmpty())
        assertEquals(1, outlineScene(Outline(triangle)).shapes.size)
        assertEquals(1, outlineScene(Outline(triangle), me = PreviewCenter).points.size, "only the phone is a point")
    }
}

class PlayAreaDraftTest {
    @Test
    fun aCircleNeedsACentre() {
        assertNull(PlayAreaDraft(mode = AreaMode.Circle).area)
        assertNotNull(PlayAreaDraft(mode = AreaMode.Circle, center = PreviewCenter).area)
    }

    @Test
    fun theDefaultRadiusIsFiveKilometres() {
        val draft = PlayAreaDraft(mode = AreaMode.Circle, center = PreviewCenter)
        assertEquals(5, draft.radiusKm)
        assertEquals(5_000L, draft.radiusMeters)
        val span = assertNotNull(draft.area).spanMeters
        assertTrue(span in 13_000..15_000, "a 5 km circle is about 14 km corner to corner, was $span")
    }

    @Test
    fun theRadiusIndexPicksAStep() {
        val draft = PlayAreaDraft(mode = AreaMode.Circle, center = PreviewCenter, radiusIndex = RadiusKm.lastIndex)
        assertEquals(500_000L, draft.radiusMeters)
        assertTrue(assertNotNull(draft.area).spanMeters > 1_000_000)
        assertEquals(1, draft.copy(radiusIndex = -1).radiusKm)
    }

    @Test
    fun aDrawnAreaNeedsThreeCorners() {
        val draft = PlayAreaDraft(mode = AreaMode.Draw, center = PreviewCenter)
        assertNull(draft.area)
        assertNull(draft.copy(outline = Outline(triangle.take(2))).area)
        assertEquals(listOf(triangle), draft.copy(outline = Outline(triangle)).area?.rings)
    }

    @Test
    fun eachModeKeepsItsInputWhenSwitching() {
        val draft = PlayAreaDraft(mode = AreaMode.Circle, center = PreviewCenter, radiusIndex = 6, outline = Outline(triangle))
        val circle = assertNotNull(draft.area)
        val drawn = assertNotNull(draft.copy(mode = AreaMode.Draw).area)
        assertEquals(48, circle.rings.single().size)
        assertEquals(3, drawn.rings.single().size)
        assertEquals(circle, draft.copy(mode = AreaMode.Draw).copy(mode = AreaMode.Circle).area)
    }

    @Test
    fun aPlaceIsTheOutlineOfTheChosenRegion() {
        val place = Place(RegionLevel(8, "Cities"), Region("r1", "Town", listOf(triangle)))
        val draft = PlayAreaDraft(center = PreviewCenter)
        assertEquals(AreaMode.Place, draft.mode, "a place is the first thing offered")
        assertNull(draft.area, "until one is chosen")
        assertEquals(listOf(triangle), draft.withDefaultPlace(listOf(place)).area?.rings)
        assertNull(draft.withDefaultPlace(emptyList()).area)
    }

    @Test
    fun theDefaultPlaceIsTheBiggestCitySizedOne() {
        fun square(
            name: String,
            halfE6: Long,
        ): Place {
            val ring = listOf(corner(-halfE6, -halfE6), corner(-halfE6, halfE6), corner(halfE6, halfE6), corner(halfE6, -halfE6))
            return Place(RegionLevel(halfE6.toInt(), name), Region(name, name, listOf(ring)))
        }
        val state = square("state", 2_000_000)
        val county = square("county", 500_000)
        val city = square("city", 150_000)
        val district = square("district", 20_000)
        assertEquals(city, ChosenPlace.default(listOf(state, county, city, district)))
        assertEquals(city, ChosenPlace.default(listOf(city, district)))
        assertEquals(state, ChosenPlace.default(listOf(state)), "a too big place beats none")
        assertNull(ChosenPlace.default(emptyList()))
    }

    @Test
    fun theLocationOnlyFillsAnUnsetCentre() {
        val here = corner(500, 500)
        assertEquals(here, PlayAreaDraft().withCenterIfUnset(here).center)
        assertEquals(PreviewCenter, PlayAreaDraft(mode = AreaMode.Circle, center = PreviewCenter).withCenterIfUnset(here).center)
    }
}
