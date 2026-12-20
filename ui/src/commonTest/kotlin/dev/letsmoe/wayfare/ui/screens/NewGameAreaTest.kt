package dev.letsmoe.wayfare.ui.screens

import dev.letsmoe.wayfare.engine.table
import dev.letsmoe.wayfare.games.BuiltInGame
import dev.letsmoe.wayfare.games.BuiltInGames
import dev.letsmoe.wayfare.session.StationKind
import dev.letsmoe.wayfare.session.model.LatLon
import dev.letsmoe.wayfare.ui.preview.PreviewCenter
import dev.letsmoe.wayfare.ui.preview.PreviewGeoData
import dev.letsmoe.wayfare.ui.preview.PreviewPlatform
import dev.letsmoe.wayfare.ui.preview.PreviewWayfare
import dev.letsmoe.wayfare.ui.screens.newgame.AreaMode
import dev.letsmoe.wayfare.ui.screens.newgame.Load
import dev.letsmoe.wayfare.ui.screens.newgame.NewGameViewModel
import dev.letsmoe.wayfare.ui.screens.newgame.Outline
import dev.letsmoe.wayfare.ui.screens.newgame.RadiusKm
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
import kotlin.test.assertTrue

/** What the new-game screens fetch for an area, and when. */
@OptIn(ExperimentalCoroutinesApi::class)
class NewGameAreaTest {
    private val dispatcher = StandardTestDispatcher()
    private val geo = PreviewGeoData(latencyMillis = 10)

    @BeforeTest
    fun setUp() = Dispatchers.setMain(dispatcher)

    @AfterTest
    fun tearDown() = Dispatchers.resetMain()

    /** Opens [game] with a circle around the phone, unless [mode] says otherwise. */
    private suspend fun TestScope.open(
        game: BuiltInGame,
        mode: AreaMode = AreaMode.Circle,
    ): NewGameViewModel {
        val viewModel = NewGameViewModel(PreviewWayfare(geoData = geo), PreviewPlatform())
        advanceUntilIdle()
        viewModel.pickGame(game)
        viewModel.updateHideAndSeek { it.copy(area = it.area.copy(mode = mode)) }
        viewModel.updateClaimTheMap { it.copy(area = it.area.copy(mode = mode)) }
        advanceUntilIdle()
        return viewModel
    }

    @Test
    fun theGameStartsOnTheCityThePhoneIsIn() =
        runTest(dispatcher) {
            val viewModel = open(BuiltInGames.hideAndSeek, mode = AreaMode.Place)
            val state = viewModel.state.value
            assertEquals(3, state.places.valueOrNull?.size)
            assertEquals(
                "Preview City",
                state.hideAndSeek.area.place
                    ?.name,
            )
            assertTrue(state.stations is Load.Loaded)
            assertTrue(state.canContinue)
        }

    @Test
    fun lookingSomewhereElseOffersItsPlaces() =
        runTest(dispatcher) {
            val viewModel = open(BuiltInGames.claimTheMap, mode = AreaMode.Place)
            val elsewhere = LatLon(PreviewCenter.latE6 + 1_000_000, PreviewCenter.lonE6)
            geo.calls.clear()
            viewModel.lookUpPlaces(elsewhere)
            advanceUntilIdle()
            val state = viewModel.state.value
            assertEquals(elsewhere, state.placesAround)
            assertEquals(elsewhere, state.area?.center, "the default place there is centred on the point")
            assertEquals("levels", geo.calls.first(), "the regions of the new area are fetched")
        }

    @Test
    fun aCityStartsWithEveryKindAndABigAreaWithRailOnly() =
        runTest(dispatcher) {
            val viewModel = open(BuiltInGames.hideAndSeek)
            assertEquals(StationKind.entries.toSet(), viewModel.state.value.hideAndSeek.stationKinds)

            viewModel.updateHideAndSeek { it.copy(area = it.area.copy(radiusIndex = RadiusKm.lastIndex)) }
            advanceUntilIdle()
            assertEquals(setOf(StationKind.Rail), viewModel.state.value.hideAndSeek.stationKinds)
            assertEquals("stations: Rail", geo.calls.last { it.startsWith("stations") })
        }

    @Test
    fun theKindsFilterWhatIsFound() =
        runTest(dispatcher) {
            val viewModel = open(BuiltInGames.hideAndSeek)
            val all =
                viewModel.state.value.stations.valueOrNull
                    .orEmpty()
            assertEquals(9, all.size)

            viewModel.updateHideAndSeek { it.copy(chosenKinds = setOf(StationKind.Tram)) }
            advanceUntilIdle()
            val trams =
                viewModel.state.value.stations.valueOrNull
                    .orEmpty()
            assertEquals(4, trams.size)
            assertTrue(trams.all { StationKind.Tram in it.kinds })
        }

    @Test
    fun changingTheKindsOnlyFetchesStationsOnce() =
        runTest(dispatcher) {
            val viewModel = open(BuiltInGames.hideAndSeek)
            geo.calls.clear()
            viewModel.updateHideAndSeek { it.copy(chosenKinds = setOf(StationKind.Rail, StationKind.Tram)) }
            viewModel.updateHideAndSeek { it.copy(chosenKinds = setOf(StationKind.Rail)) }
            advanceUntilIdle()
            assertEquals(listOf("stations: Rail"), geo.calls)
        }

    @Test
    fun aChosenKindSurvivesAChangeOfArea() =
        runTest(dispatcher) {
            val viewModel = open(BuiltInGames.hideAndSeek)
            viewModel.updateHideAndSeek { it.copy(chosenKinds = setOf(StationKind.Tram)) }
            viewModel.updateHideAndSeek { it.copy(area = it.area.copy(radiusIndex = RadiusKm.lastIndex)) }
            advanceUntilIdle()
            assertEquals(setOf(StationKind.Tram), viewModel.state.value.hideAndSeek.stationKinds)
        }

    @Test
    fun withoutAnyKindNothingIsAskedFor() =
        runTest(dispatcher) {
            val viewModel = open(BuiltInGames.hideAndSeek)
            geo.calls.clear()
            viewModel.updateHideAndSeek { it.copy(chosenKinds = emptySet()) }
            advanceUntilIdle()
            assertTrue(geo.calls.isEmpty())
            assertFalse(viewModel.state.value.canContinue)
        }

    @Test
    fun districtsAreOnlyFetchedWhenSwitchedOnAndUseTheFinestDistrictLevel() =
        runTest(dispatcher) {
            val viewModel = open(BuiltInGames.hideAndSeek)
            assertTrue(geo.calls.none { it == "levels" || it.startsWith("regions") })
            assertTrue(viewModel.state.value.canContinue)

            viewModel.updateHideAndSeek { it.copy(includeDistricts = true) }
            advanceUntilIdle()
            assertEquals(listOf("levels", "regions: 10"), geo.calls.takeLast(2))
            assertEquals(10, viewModel.state.value.regionLevel)
            assertTrue(viewModel.state.value.regions is Load.Loaded)
        }

    @Test
    fun pickingAnotherLevelFetchesOnlyItsRegions() =
        runTest(dispatcher) {
            val viewModel = open(BuiltInGames.hideAndSeek)
            viewModel.updateHideAndSeek { it.copy(includeDistricts = true) }
            advanceUntilIdle()
            geo.calls.clear()
            viewModel.updateHideAndSeek { it.copy(districtLevel = 9) }
            advanceUntilIdle()
            assertEquals(listOf("regions: 9"), geo.calls)
            assertEquals(9, viewModel.state.value.regionLevel)
        }

    @Test
    fun aNewAreaFetchesTheLevelsAgain() =
        runTest(dispatcher) {
            val viewModel = open(BuiltInGames.claimTheMap)
            geo.calls.clear()
            viewModel.updateClaimTheMap { it.copy(area = it.area.copy(radiusIndex = 8)) }
            advanceUntilIdle()
            // The default level depends on the area's size (RegionLevels.default); here only the refetch matters.
            assertEquals("levels", geo.calls.first())
            assertTrue(geo.calls.last().startsWith("regions: "), "${geo.calls}")
        }

    @Test
    fun claimTheMapOffersTheRegionsOfTheChosenLevel() =
        runTest(dispatcher) {
            val viewModel = open(BuiltInGames.claimTheMap)
            assertEquals(listOf("levels", "regions: 10"), geo.calls.takeLast(2))
            assertTrue(viewModel.state.value.canContinue)

            viewModel.updateClaimTheMap { it.copy(regionLevel = 4) }
            advanceUntilIdle()
            assertEquals("regions: 4", geo.calls.last())

            var created: String? = null
            viewModel.create { created = it }
            advanceUntilIdle()
            assertNotNull(created)
        }

    @Test
    fun theRequestCarriesTheShapeOfTheArea() =
        runTest(dispatcher) {
            val viewModel = open(BuiltInGames.claimTheMap)
            val state = viewModel.state.value
            val request = assertNotNull(NewGameViewModel.requestOf(state))
            assertEquals(
                3,
                request.params["regions"]
                    .table
                    ?.items
                    ?.size,
            )
            assertNotNull(request.params["play_area"].table)
        }

    @Test
    fun aDrawnAreaIsFetchedOnceItHasThreeCorners() =
        runTest(dispatcher) {
            val viewModel = open(BuiltInGames.hideAndSeek)
            viewModel.updateHideAndSeek { it.copy(area = it.area.copy(mode = AreaMode.Draw)) }
            advanceUntilIdle()
            assertEquals(Load.Idle, viewModel.state.value.stations, "nothing is drawn yet")
            assertFalse(viewModel.state.value.canContinue)

            val corners =
                listOf(PreviewCenter, LatLon(PreviewCenter.latE6 + 9_000, PreviewCenter.lonE6)) +
                    LatLon(PreviewCenter.latE6, PreviewCenter.lonE6 + 9_000)
            viewModel.updateHideAndSeek { it.copy(area = it.area.copy(outline = Outline(corners.take(2)))) }
            advanceUntilIdle()
            assertFalse(viewModel.state.value.canContinue, "two corners are not an area")

            viewModel.updateHideAndSeek { it.copy(area = it.area.copy(outline = Outline(corners))) }
            advanceUntilIdle()
            assertTrue(viewModel.state.value.stations is Load.Loaded)
            assertTrue(viewModel.state.value.canContinue)
            assertEquals(
                listOf(corners),
                viewModel.state.value.area
                    ?.rings,
            )
        }

    @Test
    fun aFailedLevelFetchCanBeRetried() =
        runTest(dispatcher) {
            val viewModel = open(BuiltInGames.claimTheMap)
            geo.failures = 1
            viewModel.updateClaimTheMap { it.copy(area = it.area.copy(radiusIndex = 8)) }
            advanceUntilIdle()
            assertTrue(viewModel.state.value.regionLevels is Load.Failed)
            assertFalse(viewModel.state.value.regions is Load.Failed, "the regions wait for the levels")

            viewModel.retry()
            advanceUntilIdle()
            assertTrue(viewModel.state.value.regionLevels is Load.Loaded)
            assertTrue(viewModel.state.value.regions is Load.Loaded)
        }
}
