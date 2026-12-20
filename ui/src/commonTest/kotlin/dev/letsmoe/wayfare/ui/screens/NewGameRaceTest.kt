package dev.letsmoe.wayfare.ui.screens

import dev.letsmoe.wayfare.engine.long
import dev.letsmoe.wayfare.engine.table
import dev.letsmoe.wayfare.engine.text
import dev.letsmoe.wayfare.games.BuiltInGames
import dev.letsmoe.wayfare.session.GeoData
import dev.letsmoe.wayfare.session.MissingSuburb
import dev.letsmoe.wayfare.session.Place
import dev.letsmoe.wayfare.session.PlayArea
import dev.letsmoe.wayfare.session.RacePresets
import dev.letsmoe.wayfare.session.Region
import dev.letsmoe.wayfare.session.RegionLevel
import dev.letsmoe.wayfare.session.Station
import dev.letsmoe.wayfare.session.StationKind
import dev.letsmoe.wayfare.session.ZoneGrouping
import dev.letsmoe.wayfare.session.model.LatLon
import dev.letsmoe.wayfare.ui.preview.PreviewCenter
import dev.letsmoe.wayfare.ui.preview.PreviewGeoData
import dev.letsmoe.wayfare.ui.preview.PreviewPlatform
import dev.letsmoe.wayfare.ui.preview.PreviewWayfare
import dev.letsmoe.wayfare.ui.screens.newgame.AreaMode
import dev.letsmoe.wayfare.ui.screens.newgame.Load
import dev.letsmoe.wayfare.ui.screens.newgame.NewGameState
import dev.letsmoe.wayfare.ui.screens.newgame.NewGameViewModel
import dev.letsmoe.wayfare.ui.screens.newgame.RaceDeck
import dev.letsmoe.wayfare.ui.screens.newgame.RaceMarks
import dev.letsmoe.wayfare.ui.screens.newgame.RacePoint
import dev.letsmoe.wayfare.ui.screens.newgame.RaceStart
import dev.letsmoe.wayfare.ui.screens.newgame.RaceZoneCounts
import dev.letsmoe.wayfare.ui.screens.newgame.RaceZones
import dev.letsmoe.wayfare.ui.screens.newgame.missingSuburbLines
import dev.letsmoe.wayfare.ui.screens.newgame.raceScene
import dev.letsmoe.wayfare.ui.screens.newgame.valueOrNull
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Map data with the suburbs of the Brisbane preset as small boxes on a grid inside its area,
 * except the ones in [absent]. Records what was asked, as `regions: 9 across 12 km`.
 */
private class SuburbGeoData(
    private val absent: Set<String> = emptySet(),
) : GeoData {
    val calls = mutableListOf<String>()
    val preset = RacePresets.brisbane

    override suspend fun stations(
        area: PlayArea,
        kinds: Set<StationKind>,
    ): List<Station> = emptyList()

    override suspend fun regionLevels(area: PlayArea): List<RegionLevel> {
        calls += "levels"
        // The finest level last: that is the one a map-made race starts with.
        return listOf(RegionLevel(9, "Suburbs and localities"), RegionLevel(10, "Wards"))
    }

    override suspend fun regions(
        area: PlayArea,
        level: Int,
    ): List<Region> {
        calls += "regions: $level"
        if (level != preset.level) {
            return listOf(Region("ward-1", "North", listOf(box(0, 0, 4))), Region("ward-2", "South", listOf(box(5, 0, 4))))
        }
        val names = preset.zones.flatMap { it.suburbs }.filterNot { it in absent }
        return names.mapIndexed { index, name -> Region("suburb-$index", name, listOf(box(index / GRID, index % GRID, 1))) }
    }

    /** A box of [size] cells at row/column in a grid of 0.01 degree cells inside the preset's area. */
    private fun box(
        row: Int,
        column: Int,
        size: Int,
    ): List<LatLon> {
        val lat = -27_700_000L + row * CELL
        val lon = 152_700_000L + column * CELL
        val edge = size * CELL - CELL / 2
        return listOf(LatLon(lat, lon), LatLon(lat, lon + edge), LatLon(lat + edge, lon + edge), LatLon(lat + edge, lon))
    }

    override suspend fun placesAt(point: LatLon) = emptyList<Place>()

    private companion object {
        const val GRID = 20
        const val CELL = 10_000L
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class NewGameRaceTest {
    private val dispatcher = StandardTestDispatcher()

    @BeforeTest
    fun setUp() = Dispatchers.setMain(dispatcher)

    @AfterTest
    fun tearDown() = Dispatchers.resetMain()

    /** Opens Race with a circle around the phone. */
    private suspend fun TestScope.open(
        geo: GeoData = PreviewGeoData(latencyMillis = 10),
        location: LatLon? = PreviewCenter,
    ): NewGameViewModel {
        val viewModel = NewGameViewModel(PreviewWayfare(geoData = geo), PreviewPlatform(location = location))
        advanceUntilIdle()
        viewModel.pickGame(BuiltInGames.race)
        viewModel.updateRace { it.copy(area = it.area.copy(mode = AreaMode.Circle)) }
        advanceUntilIdle()
        return viewModel
    }

    private fun NewGameViewModel.request() = assertNotNull(NewGameViewModel.requestOf(state.value))

    @Test
    fun suburbsCanBeGroupedIntoFewerZonesAndEdited() =
        runTest(dispatcher) {
            // The preset's suburbs, but used as a map-made race's regions: about 280 of them.
            val viewModel = open(SuburbGeoData())
            viewModel.updateRace { it.copy(regionLevel = 9) }
            advanceUntilIdle()
            val suburbs =
                viewModel.state.value.regions.valueOrNull
                    .orEmpty()
            assertTrue(suburbs.size > 100, "${suburbs.size} suburbs")
            viewModel.updateRace { it.copy(grouping = it.grouping.copy(enabled = true, count = 12)) }
            assertEquals(12, viewModel.state.value.raceSetup.zones.zones.size)
            assertEquals(
                12,
                viewModel
                    .request()
                    .params["zones"]
                    .table
                    ?.items
                    ?.size,
            )

            val groups =
                viewModel.state.value.race.grouping
                    .groups(suburbs)
            val renamed = ZoneGrouping.rename(groups, groups.first().id, "Our patch")
            viewModel.updateRace { it.copy(grouping = it.grouping.copy(edited = renamed)) }
            assertTrue(
                viewModel.state.value.raceSetup.zones.zones
                    .any { it.name == "Our patch" },
            )

            viewModel.updateRace { it.copy(grouping = it.grouping.copy(count = 20, edited = null)) }
            assertEquals(20, viewModel.state.value.raceSetup.zones.zones.size, "a new count starts afresh")
        }

    @Test
    fun everyRegionOfTheLevelIsAZone() =
        runTest(dispatcher) {
            val viewModel = open()
            val state = viewModel.state.value
            assertEquals(3, state.regions.valueOrNull?.size)
            assertEquals(state.regions.valueOrNull, state.raceSetup.zones.zones)
            assertTrue(
                state.raceSetup.zones.missing
                    .isEmpty(),
            )
            assertTrue(state.canContinue)
        }

    @Test
    fun theFinishZoneDefaultsToTheOneFarthestFromTheStart() =
        runTest(dispatcher) {
            val viewModel = open()
            val setup = viewModel.state.value.raceSetup
            val zones = setup.zones.zones
            // The preview's regions sit side by side, the first farthest west; the phone is in the middle.
            assertEquals(zones.first().id, setup.finishZone)
            assertEquals(RaceZones.centre(zones.first()), setup.finish?.position)
            assertEquals("Finish", setup.finish?.name)
            assertFalse(setup.finishOutsideZone)
        }

    @Test
    fun theRequestHasTheContractsParameters() =
        runTest(dispatcher) {
            val viewModel = open()
            val state = viewModel.state.value
            val request = viewModel.request()
            assertEquals(BuiltInGames.race.id, request.gameType)
            val params = request.params
            assertEquals(3, params["zones"].table?.items?.size)
            assertEquals(state.raceSetup.finishZone, params["finish_zone"].text)
            val finish = assertNotNull(params["finish"].table)
            assertEquals(300L, finish["radius_m"].long)
            assertEquals("Finish", finish["name"].text)
            val start = assertNotNull(params["start"].table)
            assertEquals(PreviewCenter.latE6, start["lat"].long)
            assertEquals(PreviewCenter.lonE6, start["lon"].long)
            assertEquals("Start", start["name"].text)
            assertEquals(7 * 60 * 60_000L, params["duration_ms"].long)
            assertEquals("general", params["deck"].text)
            assertNotNull(params["geo_scale"].long)
        }

    @Test
    fun theFinishZonePointRadiusLengthAndDeckAreTheirOwnChoices() =
        runTest(dispatcher) {
            val viewModel = open()
            val zone =
                viewModel.state.value.raceSetup.zones.zones
                    .last()
            val spot = LatLon(PreviewCenter.latE6, PreviewCenter.lonE6 + 9_000)
            viewModel.updateRace {
                it.copy(
                    finishZone = zone.id,
                    finish = RacePoint(spot, "Pub"),
                    finishRadiusMeters = 150,
                    durationMinutes = 90,
                    deck = RaceDeck.Brisbane,
                )
            }
            val params = viewModel.request().params
            assertEquals(zone.id, params["finish_zone"].text)
            val finish = assertNotNull(params["finish"].table)
            assertEquals(spot.latE6, finish["lat"].long)
            assertEquals(spot.lonE6, finish["lon"].long)
            assertEquals(150L, finish["radius_m"].long)
            assertEquals("Pub", finish["name"].text)
            assertEquals(90 * 60_000L, params["duration_ms"].long)
            assertEquals("brisbane", params["deck"].text)
        }

    @Test
    fun theStartIsOptional() =
        runTest(dispatcher) {
            val viewModel = open()
            viewModel.updateRace { it.copy(start = RaceStart.None) }
            assertNull(viewModel.request().params["start"].table)
            val elsewhere = LatLon(PreviewCenter.latE6 + 500, PreviewCenter.lonE6)
            viewModel.updateRace { it.copy(start = RaceStart.At(RacePoint(elsewhere, "Corner"))) }
            val start = assertNotNull(viewModel.request().params["start"].table)
            assertEquals(elsewhere.latE6, start["lat"].long)
            assertEquals("Corner", start["name"].text)
        }

    @Test
    fun withoutALocationThereIsNoStartUntilOneIsChosen() =
        runTest(dispatcher) {
            val viewModel = NewGameViewModel(PreviewWayfare(geoData = PreviewGeoData(10)), PreviewPlatform(location = null))
            advanceUntilIdle()
            viewModel.pickGame(BuiltInGames.race)
            viewModel.updateRace { it.copy(area = it.area.copy(mode = AreaMode.Circle, center = PreviewCenter)) }
            advanceUntilIdle()
            assertNull(viewModel.state.value.raceSetup.start)
            assertTrue(viewModel.state.value.canContinue)
            assertNull(viewModel.request().params["start"].table)
        }

    @Test
    fun aFinishPointOutsideTheFinishZoneIsFlagged() =
        runTest(dispatcher) {
            val viewModel = open()
            viewModel.updateRace { it.copy(finish = RacePoint(LatLon(PreviewCenter.latE6 + 900_000, PreviewCenter.lonE6), "Far")) }
            assertTrue(viewModel.state.value.raceSetup.finishOutsideZone)
            assertTrue(viewModel.state.value.canContinue, "allowed, but flagged")
        }

    @Test
    fun theRaceNeedsAnAreaAndTwoZones() =
        runTest(dispatcher) {
            val viewModel = NewGameViewModel(PreviewWayfare(geoData = PreviewGeoData(10)), PreviewPlatform(location = null))
            advanceUntilIdle()
            viewModel.pickGame(BuiltInGames.race)
            advanceUntilIdle()
            assertFalse(viewModel.state.value.canContinue)
            assertNull(NewGameViewModel.requestOf(viewModel.state.value))
            assertNull(NewGameViewModel.requestOf(NewGameState(game = BuiltInGames.race, regions = Load.Loaded(emptyList()))))
            assertEquals(null, RaceZoneCounts.warning(2))
            assertNotNull(RaceZoneCounts.warning(1))
            assertNotNull(RaceZoneCounts.warning(RaceZoneCounts.MAX + 1))
        }

    @Test
    fun theLevelPickedDecidesWhichRegionsAreFetched() =
        runTest(dispatcher) {
            val geo = PreviewGeoData(latencyMillis = 10)
            val viewModel = open(geo)
            geo.calls.clear()
            viewModel.updateRace { it.copy(regionLevel = 9) }
            advanceUntilIdle()
            assertEquals(listOf("regions: 9"), geo.calls)
            assertTrue(
                viewModel.state.value.raceSetup.zones.zones
                    .all { it.id.startsWith("r9-") },
            )
        }

    // The Brisbane preset

    @Test
    fun thePresetFetchesSuburbsOfItsAreaAndSetsTheRestOfTheGame() =
        runTest(dispatcher) {
            val geo = SuburbGeoData()
            val viewModel = open(geo)
            geo.calls.clear()
            viewModel.updateRace { it.withPreset(RacePresets.brisbane) }
            advanceUntilIdle()
            assertEquals(listOf("regions: 9"), geo.calls, "the preset knows its level, so the levels are not fetched")
            val state = viewModel.state.value
            assertEquals(RacePresets.brisbane.area, state.area)
            assertEquals(27, state.raceSetup.zones.zones.size)
            assertTrue(
                state.raceSetup.zones.missing
                    .isEmpty(),
            )
            assertTrue(state.canContinue)

            val params = viewModel.request().params
            assertEquals("no-mans-land", params["finish_zone"].text)
            val finish = assertNotNull(params["finish"].table)
            assertEquals("Logan Hyperdome", finish["name"].text)
            assertEquals(RacePresets.brisbane.finish.position.latE6, finish["lat"].long)
            val start = assertNotNull(params["start"].table)
            assertEquals("Shorncliffe station", start["name"].text)
            assertEquals(RacePresets.brisbane.start.position.lonE6, start["lon"].long)
            assertEquals("brisbane", params["deck"].text)
            assertEquals(7 * 60 * 60_000L, params["duration_ms"].long)
            assertEquals(27, params["zones"].table?.items?.size)
        }

    @Test
    fun aPresetZoneIsTheUnionOfItsSuburbs() =
        runTest(dispatcher) {
            val geo = SuburbGeoData()
            val viewModel = open(geo)
            viewModel.updateRace { it.withPreset(RacePresets.brisbane) }
            advanceUntilIdle()
            val zones = viewModel.state.value.raceSetup.zones.zones
            RacePresets.brisbane.zones.forEach { preset ->
                val zone = assertNotNull(zones.firstOrNull { it.id == preset.id }, preset.name)
                assertEquals(preset.name, zone.name)
                assertEquals(preset.suburbs.size, zone.rings.size, "one ring per suburb in ${preset.name}")
            }
            val regions =
                viewModel.state.value.regions.valueOrNull
                    .orEmpty()
            val aspley = regions.first { it.name == "Aspley" }
            val northside = zones.first { it.name == "Northside" }
            val inside = LatLon(aspley.rings.first()[0].latE6 + 1_000, aspley.rings.first()[0].lonE6 + 1_000)
            assertTrue(inside in PlayArea(northside.rings))
            assertFalse(inside in PlayArea(zones.first { it.name == "Rural" }.rings))
        }

    @Test
    fun suburbsTheMapDoesNotHaveAreReportedNotSilentlyDropped() =
        runTest(dispatcher) {
            val geo = SuburbGeoData(absent = setOf("Brighton", "Lota", "Nudgee Beach", "Nudgee", "Banyo"))
            val viewModel = open(geo)
            viewModel.updateRace { it.withPreset(RacePresets.brisbane) }
            advanceUntilIdle()
            val zones = viewModel.state.value.raceSetup.zones
            assertEquals(
                listOf(
                    MissingSuburb("Northside", "Brighton"),
                    MissingSuburb("Not an Actual Beach", "Nudgee Beach"),
                    MissingSuburb("Not an Actual Beach", "Nudgee"),
                    MissingSuburb("Not an Actual Beach", "Banyo"),
                    MissingSuburb("Eastside", "Lota"),
                ),
                zones.missing,
            )
            assertEquals(26, zones.zones.size, "a zone with no suburb at all is left out")
            assertFalse(zones.zones.any { it.name == "Not an Actual Beach" })
            val northside = zones.zones.first { it.name == "Northside" }
            assertEquals(
                RacePresets.brisbane.zones
                    .first()
                    .suburbs.size - 1,
                northside.rings.size,
            )
            assertTrue(viewModel.state.value.canContinue, "the race is still playable")
            assertEquals(
                listOf("Northside: Brighton", "Not an Actual Beach: Nudgee Beach, Nudgee, Banyo", "Eastside: Lota"),
                missingSuburbLines(zones.missing),
            )
        }

    @Test
    fun withoutTheFinishZoneTheRaceCannotStart() =
        runTest(dispatcher) {
            val finishZone = RacePresets.brisbane.zones.first { it.name == RacePresets.brisbane.finishZone }
            val viewModel = open(SuburbGeoData(absent = finishZone.suburbs.toSet()))
            viewModel.updateRace { it.withPreset(RacePresets.brisbane) }
            advanceUntilIdle()
            val state = viewModel.state.value
            assertEquals(finishZone.suburbs.size, state.raceSetup.zones.missing.size)
            // The finish zone is gone, so another one is offered; the preset's finish point is kept.
            assertNotNull(state.raceSetup.finishZone)
            assertFalse(state.raceSetup.finishZone == finishZone.id)
        }

    @Test
    fun leavingThePresetGoesBackToOneZonePerRegion() =
        runTest(dispatcher) {
            val geo = SuburbGeoData()
            val viewModel = open(geo)
            val before = viewModel.state.value.raceSetup.zones.zones
            viewModel.updateRace { it.withPreset(RacePresets.brisbane) }
            advanceUntilIdle()
            assertEquals(27, viewModel.state.value.raceSetup.zones.zones.size)
            geo.calls.clear()
            viewModel.updateRace { it.withoutPreset() }
            advanceUntilIdle()
            val state = viewModel.state.value
            assertEquals(before, state.raceSetup.zones.zones)
            assertEquals(RaceStart.Here, state.race.start)
            assertEquals(RaceDeck.General, state.race.deck)
            assertEquals("Start", state.raceSetup.start?.name)
            assertEquals(listOf("regions: 10"), geo.calls, "the levels of the area are still known")
        }

    @Test
    fun theRegionsOfTheOldSourceAreNeverTheNewSourcesZones() =
        runTest(dispatcher) {
            val viewModel = open(SuburbGeoData())
            viewModel.updateRace { it.withPreset(RacePresets.brisbane) }
            // Before the suburbs arrive there are no zones, rather than the old level's regions as zones.
            assertEquals(Load.Idle, viewModel.state.value.regions)
            assertTrue(
                viewModel.state.value.raceSetup.zones.zones
                    .isEmpty(),
            )
            assertFalse(viewModel.state.value.canContinue)
        }

    // The map and the helpers

    @Test
    fun theSceneShowsTheZonesTheFinishZoneAndBothMarkers() =
        runTest(dispatcher) {
            val setup = open().state.value.raceSetup
            val marks = RaceMarks(setup.finishZone, setup.start, setup.finish, 300, null)
            val scene = raceScene(setup.zones.zones, marks)
            assertEquals(setup.zones.zones.map { it.id } + "finish-radius", scene.shapes.map { it.id })
            assertTrue(
                scene.shapes
                    .first { it.id == setup.finishZone }
                    .label
                    .orEmpty()
                    .endsWith("(finish zone)"),
            )
            assertEquals(listOf("Start: Start", "Finish: Finish"), scene.points.map { it.label })
            assertEquals(setup.zones.zones.size, raceScene(setup.zones.zones, marks.copy(finishRadiusMeters = 0)).shapes.size)
        }

    @Test
    fun theCentreOfAZoneLiesInsideIt() {
        // A U shape: the middle of its bounds is in the gap.
        val u =
            Region(
                "u",
                "U",
                listOf(
                    listOf(
                        LatLon(0, 0),
                        LatLon(0, 30_000),
                        LatLon(30_000, 30_000),
                        LatLon(30_000, 20_000),
                        LatLon(10_000, 20_000),
                        LatLon(10_000, 10_000),
                        LatLon(30_000, 10_000),
                        LatLon(30_000, 0),
                    ),
                ),
            )
        val centre = RaceZones.centre(u)
        assertTrue(centre in PlayArea(u.rings), "$centre")
        val square = Region("s", "S", listOf(listOf(LatLon(0, 0), LatLon(0, 10), LatLon(10, 10), LatLon(10, 0))))
        assertEquals(LatLon(5, 5), RaceZones.centre(square))
    }

    @Test
    fun theDefaultFinishZoneIsTheFarthestOne() {
        fun box(
            id: String,
            lat: Long,
            lon: Long,
        ) = Region(
            id,
            id,
            listOf(listOf(LatLon(lat, lon), LatLon(lat, lon + 1_000), LatLon(lat + 1_000, lon + 1_000), LatLon(lat + 1_000, lon))),
        )
        val zones = listOf(box("a", 0, 0), box("b", 0, 50_000), box("c", 90_000, 0))
        assertEquals("c", RaceZones.defaultFinishZone(zones, LatLon(0, 0)))
        assertEquals("b", RaceZones.defaultFinishZone(zones, LatLon(90_000, 0)))
        assertNull(RaceZones.defaultFinishZone(emptyList(), null))
        assertNotNull(RaceZones.defaultFinishZone(zones, null))
    }
}
