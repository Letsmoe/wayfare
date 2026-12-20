package dev.letsmoe.wayfare.ui.screens

import dev.letsmoe.wayfare.engine.long
import dev.letsmoe.wayfare.engine.table
import dev.letsmoe.wayfare.engine.text
import dev.letsmoe.wayfare.games.BuiltInGames
import dev.letsmoe.wayfare.session.GeoData
import dev.letsmoe.wayfare.session.PlayArea
import dev.letsmoe.wayfare.session.Station
import dev.letsmoe.wayfare.session.StationKind
import dev.letsmoe.wayfare.session.model.LatLon
import dev.letsmoe.wayfare.ui.preview.PreviewCenter
import dev.letsmoe.wayfare.ui.preview.PreviewGeoData
import dev.letsmoe.wayfare.ui.preview.PreviewPlatform
import dev.letsmoe.wayfare.ui.preview.PreviewWayfare
import dev.letsmoe.wayfare.ui.screens.newgame.AreaMode
import dev.letsmoe.wayfare.ui.screens.newgame.BingoSettings
import dev.letsmoe.wayfare.ui.screens.newgame.HideAndSeekSettings
import dev.letsmoe.wayfare.ui.screens.newgame.Load
import dev.letsmoe.wayfare.ui.screens.newgame.NewGameState
import dev.letsmoe.wayfare.ui.screens.newgame.NewGameViewModel
import dev.letsmoe.wayfare.ui.screens.newgame.PlayAreaDraft
import dev.letsmoe.wayfare.ui.screens.newgame.TeamDrafts
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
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

class TeamDraftsTest {
    @Test
    fun startsWithTwoTeams() {
        val teams = TeamDrafts.initial()
        assertEquals(2, teams.size)
        assertEquals(teams.size, teams.map { it.id }.toSet().size)
        assertTrue(TeamDrafts.hasDistinctNames(teams))
    }

    @Test
    fun growsToSixAndNoFurther() {
        var teams = TeamDrafts.initial()
        repeat(10) { teams = TeamDrafts.add(teams) }
        assertEquals(TeamDrafts.MAX_TEAMS, teams.size)
        assertFalse(TeamDrafts.canAdd(teams))
        assertEquals(teams.size, teams.map { it.id }.toSet().size)
        assertEquals(teams.size, teams.mapNotNull { it.color }.toSet().size, "each team has its own colour")
    }

    @Test
    fun shrinksToTwoAndNoFurther() {
        var teams = TeamDrafts.add(TeamDrafts.add(TeamDrafts.initial()))
        repeat(10) { teams = TeamDrafts.remove(teams, teams.last().id) }
        assertEquals(TeamDrafts.MIN_TEAMS, teams.size)
        assertFalse(TeamDrafts.canRemove(teams))
    }

    @Test
    fun aRemovedTeamsSlotIsReused() {
        val three = TeamDrafts.add(TeamDrafts.initial())
        val without = TeamDrafts.remove(three, three[0].id)
        val again = TeamDrafts.add(without)
        assertEquals(three.map { it.id }.toSet(), again.map { it.id }.toSet())
    }

    @Test
    fun blankNamesFallBackToTheColourName() {
        val teams = TeamDrafts.rename(TeamDrafts.initial(), "team-1", "   ")
        assertEquals("Blue", TeamDrafts.cleaned(teams)[0].name)
        assertEquals(" Reds ".trim(), TeamDrafts.cleaned(TeamDrafts.rename(teams, "team-1", " Reds "))[0].name)
    }

    @Test
    fun equalNamesAreCaughtIgnoringCase() {
        val teams = TeamDrafts.rename(TeamDrafts.initial(), "team-2", "BLUE")
        assertFalse(TeamDrafts.hasDistinctNames(teams))
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class NewGameViewModelTest {
    private val dispatcher = StandardTestDispatcher()

    @BeforeTest
    fun setUp() = Dispatchers.setMain(dispatcher)

    @AfterTest
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun hideAndSeekFetchesStationsThenCreatesTheGame() =
        runTest(dispatcher) {
            val wayfare = PreviewWayfare(geoData = PreviewGeoData(latencyMillis = 10))
            val viewModel = NewGameViewModel(wayfare, PreviewPlatform())
            advanceUntilIdle()
            viewModel.pickGame(BuiltInGames.hideAndSeek)
            advanceUntilIdle()

            val state = viewModel.state.value
            assertEquals(PreviewCenter, state.hideAndSeek.area.center)
            assertTrue(state.stations is Load.Loaded)
            assertTrue(state.canContinue)

            var created: String? = null
            viewModel.create { created = it }
            advanceUntilIdle()
            assertNotNull(created)
            assertEquals("createGame: ${BuiltInGames.hideAndSeek.id} with 2 teams", wayfare.calls.single())
        }

    @Test
    fun aFailedFetchCanBeRetried() =
        runTest(dispatcher) {
            val geo = PreviewGeoData(latencyMillis = 10).apply { failures = 1 }
            val viewModel = NewGameViewModel(PreviewWayfare(geoData = geo), PreviewPlatform())
            advanceUntilIdle()
            viewModel.pickGame(BuiltInGames.hideAndSeek)
            advanceUntilIdle()
            assertTrue(viewModel.state.value.stations is Load.Failed)
            assertFalse(viewModel.state.value.canContinue)

            viewModel.retry()
            advanceUntilIdle()
            assertTrue(viewModel.state.value.stations is Load.Loaded)
        }

    @Test
    fun theRadiusIsOnlyFetchedOnceItStopsChanging() =
        runTest(dispatcher) {
            var calls = 0
            val geo =
                object : GeoData by PreviewGeoData(latencyMillis = 0) {
                    override suspend fun stations(
                        area: PlayArea,
                        kinds: Set<StationKind>,
                    ): List<Station> {
                        calls++
                        return emptyList()
                    }
                }
            val viewModel = NewGameViewModel(PreviewWayfare(geoData = geo), PreviewPlatform())
            advanceUntilIdle()
            viewModel.pickGame(BuiltInGames.hideAndSeek)
            advanceUntilIdle()
            viewModel.updateHideAndSeek { it.copy(area = it.area.copy(mode = AreaMode.Circle)) }
            advanceUntilIdle()
            val before = calls
            for (index in 4..9) viewModel.updateHideAndSeek { it.copy(area = it.area.copy(radiusIndex = index)) }
            advanceUntilIdle()
            assertEquals(before + 1, calls)
        }

    @Test
    fun withoutALocationTheCentreStaysUnsetUntilChosen() =
        runTest(dispatcher) {
            val viewModel = NewGameViewModel(PreviewWayfare(), PreviewPlatform(location = null))
            advanceUntilIdle()
            viewModel.pickGame(BuiltInGames.hideAndSeek)
            advanceUntilIdle()
            assertNull(viewModel.state.value.hideAndSeek.area.center)
            assertEquals(Load.Idle, viewModel.state.value.places, "no places without a location")
            assertFalse(viewModel.state.value.canContinue)
            viewModel.updateHideAndSeek { it.copy(area = it.area.copy(mode = AreaMode.Circle, center = PreviewCenter)) }
            advanceUntilIdle()
            assertTrue(viewModel.state.value.canContinue)
        }
}

class CreateRequestTest {
    private val stations = (0 until 3).map { Station("s$it", "S$it", LatLon(52_520_000L + it, 13_405_000)) }

    @Test
    fun hideAndSeekCarriesStationsAndTimings() {
        val state =
            NewGameState(
                game = BuiltInGames.hideAndSeek,
                hideAndSeek =
                    HideAndSeekSettings(
                        PlayAreaDraft(mode = AreaMode.Circle, center = PreviewCenter),
                        hidingMinutes = 20,
                        zoneRadiusMeters = 400,
                    ),
                stations = Load.Loaded(stations),
            )
        val request = assertNotNull(NewGameViewModel.requestOf(state))
        assertEquals(BuiltInGames.hideAndSeek.id, request.gameType)
        val stationTable = request.params["stations"].table
        assertEquals(3, stationTable?.items?.size)
        assertEquals(400L, request.params["zone_radius_m"].long)
        assertEquals(20 * 60_000L, request.params["hiding_ms"].long)
        assertEquals("Blue", request.teams.first().name)
    }

    @Test
    fun hideAndSeekWaitsForStations() {
        val state =
            NewGameState(
                game = BuiltInGames.hideAndSeek,
                hideAndSeek = HideAndSeekSettings(PlayAreaDraft(mode = AreaMode.Circle, center = PreviewCenter)),
            )
        assertNull(NewGameViewModel.requestOf(state))
        assertFalse(state.canContinue)
    }

    @Test
    fun bingoNeedsNoMapData() {
        val state = NewGameState(game = BuiltInGames.bingo, bingo = BingoSettings(size = 4, durationMinutes = 60))
        val request = assertNotNull(NewGameViewModel.requestOf(state))
        assertEquals(4L, request.params["size"].long)
        assertEquals(60 * 60_000L, request.params["duration_ms"].long)
        assertTrue(state.canContinue)
        assertEquals(BuiltInGames.bingo.id, request.gameType)
        assertNull(request.params["name"].text)
    }
}
