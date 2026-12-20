package dev.letsmoe.wayfare.ui.screens

import dev.letsmoe.wayfare.session.PlayArea
import dev.letsmoe.wayfare.session.Region
import dev.letsmoe.wayfare.session.RegionLevel
import dev.letsmoe.wayfare.session.Station
import dev.letsmoe.wayfare.session.StationKind
import dev.letsmoe.wayfare.ui.preview.PreviewCenter
import dev.letsmoe.wayfare.ui.screens.newgame.RegionCounts
import dev.letsmoe.wayfare.ui.screens.newgame.RegionLevels
import dev.letsmoe.wayfare.ui.screens.newgame.StationKinds
import dev.letsmoe.wayfare.ui.screens.newgame.StationMarkers
import dev.letsmoe.wayfare.ui.screens.newgame.playAreaScene
import dev.letsmoe.wayfare.ui.screens.newgame.stationSummary
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RegionLevelsTest {
    private val germany =
        listOf(RegionLevel(4, "States"), RegionLevel(6, "Districts"), RegionLevel(8, "Cities and towns"), RegionLevel(10, "City districts"))

    @Test
    fun theDefaultIsTheFinestLevelThatMentionsDistricts() {
        assertEquals(10, RegionLevels.default(germany))
        assertEquals(6, RegionLevels.default(germany.take(3)))
    }

    @Test
    fun withoutADistrictLevelTheFinestOneIsTheDefault() {
        assertEquals(8, RegionLevels.default(listOf(RegionLevel(4, "States"), RegionLevel(8, "Cities and towns"))))
        assertEquals(4, RegionLevels.default(listOf(RegionLevel(4, "States"))))
    }

    @Test
    fun theLabelIsMatchedWithoutRegardToCase() {
        assertEquals(
            9,
            RegionLevels.default(listOf(RegionLevel(4, "States"), RegionLevel(9, "DISTRICTS"), RegionLevel(10, "Neighbourhoods"))),
        )
    }

    @Test
    fun anAreaWithoutLevelsHasNoDefault() {
        assertNull(RegionLevels.default(emptyList()))
        assertNull(RegionLevels.effective(6, emptyList()))
    }

    @Test
    fun aChosenLevelIsKeptOnlyWhileTheAreaStillHasIt() {
        assertEquals(8, RegionLevels.effective(8, germany))
        assertEquals(10, RegionLevels.effective(null, germany))
        assertEquals(10, RegionLevels.effective(9, germany), "level 9 is gone after the area changed")
    }
}

class RegionLevelsBySizeTest {
    private val germany =
        listOf(RegionLevel(4, "States"), RegionLevel(6, "Districts"), RegionLevel(8, "Cities and towns"), RegionLevel(9, "City districts"))

    @Test
    fun aCountrySizedAreaDefaultsToStates() {
        assertEquals(4, RegionLevels.default(germany, spanMeters = 900_000))
    }

    @Test
    fun aRegionSizedAreaDefaultsToTheSecondCoarsestLevel() {
        assertEquals(6, RegionLevels.default(germany, spanMeters = 150_000))
    }

    @Test
    fun aCityDefaultsToItsDistricts() {
        assertEquals(9, RegionLevels.default(germany, spanMeters = 20_000))
    }
}

class RegionCountsTest {
    @Test
    fun fewerThanThreeRegionsAreWarnedAbout() {
        assertTrue(RegionCounts.warning(1)!!.startsWith("Only 1 region:"))
        assertTrue(RegionCounts.warning(2) != null)
        assertNull(RegionCounts.warning(3))
    }

    @Test
    fun moreThan200RegionsAreWarnedAbout() {
        assertNull(RegionCounts.warning(200))
        assertTrue(RegionCounts.warning(201)!!.contains("201"))
    }

    @Test
    fun noRegionsAreNotAWarningHere() {
        // The form says "no regions found" itself, with a hint.
        assertNull(RegionCounts.warning(0))
    }
}

class StationChoicesTest {
    private val area = PlayArea.circle(PreviewCenter, 5_000)

    private fun stations(count: Int) = (0 until count).map { Station("s$it", "S$it", PreviewCenter) }

    @Test
    fun markersAreShownUpToThreeHundredStations() {
        assertTrue(StationMarkers.shouldShow(0))
        assertTrue(StationMarkers.shouldShow(300))
        assertFalse(StationMarkers.shouldShow(301))
    }

    @Test
    fun theSceneDropsTheMarkersOfTooManyStationsButKeepsTheOutline() {
        val few = playAreaScene(area, stations = stations(300))
        assertEquals(300, few.points.size)
        val many = playAreaScene(area, stations = stations(301))
        assertTrue(many.points.isEmpty())
        assertEquals(1, many.shapes.size, "the outline stays")
    }

    @Test
    fun withoutAnAreaOnlyThePhoneIsShown() {
        val scene = playAreaScene(null, stations = stations(3), me = PreviewCenter)
        assertTrue(scene.shapes.isEmpty())
        assertEquals(1, scene.points.size)
    }

    @Test
    fun regionsAreShownInDifferentColoursOverTheOutline() {
        val regions =
            (0 until 3).map { Region("r$it", "R$it", listOf(listOf(PreviewCenter, PreviewCenter, PreviewCenter))) }
        val scene = playAreaScene(area, regions = regions)
        assertEquals(4, scene.shapes.size)
        assertEquals(
            3,
            scene.shapes
                .drop(1)
                .map { it.color }
                .toSet()
                .size,
        )
    }

    @Test
    fun theSummaryCountsStationsAndSaysWhenTheMapHidesThem() {
        assertTrue(stationSummary(0).startsWith("No stations"))
        assertEquals("1 station found", stationSummary(1))
        assertEquals("300 stations found", stationSummary(300))
        assertTrue(stationSummary(301).contains("too many to show"))
    }

    @Test
    fun kindsAreSwitchedOnAndOff() {
        val kinds = setOf(StationKind.Rail)
        assertEquals(setOf(StationKind.Rail, StationKind.Tram), StationKinds.toggled(kinds, StationKind.Tram))
        assertEquals(emptySet(), StationKinds.toggled(kinds, StationKind.Rail))
    }

    @Test
    fun everyKindHasAPlayerFacingLabel() {
        assertEquals(StationKind.entries.toSet(), StationKinds.all.toSet())
        assertEquals(
            StationKinds.all.size,
            StationKinds.all
                .map(StationKinds::label)
                .toSet()
                .size,
        )
    }
}
