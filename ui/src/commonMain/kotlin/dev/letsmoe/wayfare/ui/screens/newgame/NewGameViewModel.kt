package dev.letsmoe.wayfare.ui.screens.newgame

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.letsmoe.wayfare.games.BuiltInGame
import dev.letsmoe.wayfare.games.BuiltInGames
import dev.letsmoe.wayfare.session.CreateGameRequest
import dev.letsmoe.wayfare.session.GameSetup
import dev.letsmoe.wayfare.session.Region
import dev.letsmoe.wayfare.session.Station
import dev.letsmoe.wayfare.session.TeamDraft
import dev.letsmoe.wayfare.session.Wayfare
import dev.letsmoe.wayfare.session.model.LatLon
import dev.letsmoe.wayfare.ui.platform.Platform
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Everything the new-game screens show. */
data class NewGameState(
    val game: BuiltInGame? = null,
    val hideAndSeek: HideAndSeekSettings = HideAndSeekSettings(),
    val claimTheMap: ClaimTheMapSettings = ClaimTheMapSettings(),
    val bingo: BingoSettings = BingoSettings(),
    val stations: Load<List<Station>> = Load.Idle,
    val districts: Load<List<Region>> = Load.Idle,
    val regions: Load<List<Region>> = Load.Idle,
    val teams: List<TeamDraft> = TeamDrafts.initial(),
    val creating: Boolean = false,
    val error: String? = null,
    /** The phone's location when the screen opened, if known: the default centre and bingo's anchor. */
    val here: LatLon? = null,
) {
    /** The centre and radius of the chosen game, if it has a play area. */
    val area: PlayArea?
        get() =
            when (game) {
                BuiltInGames.hideAndSeek -> hideAndSeek.area
                BuiltInGames.claimTheMap -> claimTheMap.area
                else -> null
            }

    /** Whether the setup form is complete enough to go on to the teams. */
    val canContinue: Boolean
        get() =
            when (game) {
                BuiltInGames.hideAndSeek -> {
                    hideAndSeek.area.center != null &&
                        stations.valueOrNull?.isNotEmpty() == true &&
                        (!hideAndSeek.includeDistricts || districts is Load.Loaded)
                }

                BuiltInGames.claimTheMap -> {
                    claimTheMap.area.center != null && regions.valueOrNull?.isNotEmpty() == true
                }

                BuiltInGames.bingo -> {
                    true
                }

                else -> {
                    false
                }
            }
}

/**
 * Walks the player through creating a game: pick the rules, set them up, name the teams. Fetching
 * map data is slow and unreliable (Overpass), so it starts a moment after the last change and can
 * be retried.
 */
class NewGameViewModel(
    private val wayfare: Wayfare,
    platform: Platform,
) : ViewModel() {
    private val mutableState = MutableStateFlow(NewGameState())
    val state: StateFlow<NewGameState> = mutableState

    private var fetchJob: Job? = null

    init {
        // Start the play area at the phone's location, unless the player has already chosen one.
        viewModelScope.launch {
            val here = platform.currentLocation.filterNotNull().first()
            mutableState.update { it.withCenterIfUnset(here) }
            refetch()
        }
    }

    fun pickGame(game: BuiltInGame) {
        mutableState.update { it.copy(game = game, error = null) }
        refetch(immediately = true)
    }

    fun updateHideAndSeek(change: (HideAndSeekSettings) -> HideAndSeekSettings) {
        val before = mutableState.value.hideAndSeek
        mutableState.update { it.copy(hideAndSeek = change(it.hideAndSeek)) }
        val after = mutableState.value.hideAndSeek
        if (before.area != after.area || before.includeDistricts != after.includeDistricts) refetch()
    }

    fun updateClaimTheMap(change: (ClaimTheMapSettings) -> ClaimTheMapSettings) {
        val before = mutableState.value.claimTheMap
        mutableState.update { it.copy(claimTheMap = change(it.claimTheMap)) }
        val after = mutableState.value.claimTheMap
        if (before.area != after.area || before.adminLevel != after.adminLevel) refetch()
    }

    fun updateBingo(change: (BingoSettings) -> BingoSettings) = mutableState.update { it.copy(bingo = change(it.bingo)) }

    fun retry() = refetch(immediately = true)

    fun addTeam() = mutableState.update { it.copy(teams = TeamDrafts.add(it.teams)) }

    fun removeTeam(id: String) = mutableState.update { it.copy(teams = TeamDrafts.remove(it.teams, id)) }

    fun renameTeam(
        id: String,
        name: String,
    ) = mutableState.update { it.copy(teams = TeamDrafts.rename(it.teams, id, name)) }

    /** Creates the game and calls [onCreated] with its id. A failure is shown in [NewGameState.error]. */
    fun create(onCreated: (String) -> Unit) {
        val request = requestOf(mutableState.value) ?: return
        mutableState.update { it.copy(creating = true, error = null) }
        viewModelScope.launch {
            try {
                val id = wayfare.createGame(request)
                mutableState.update { it.copy(creating = false) }
                onCreated(id)
            } catch (e: CancellationException) {
                throw e
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                mutableState.update { it.copy(creating = false, error = e.message ?: "Could not create the game.") }
            }
        }
    }

    private fun refetch(immediately: Boolean = false) {
        fetchJob?.cancel()
        val current = mutableState.value
        val area = current.area
        val center = area?.center
        if (current.game == null || area == null || center == null) return
        fetchJob =
            viewModelScope.launch {
                // Wait for the player to stop dragging the radius before asking Overpass.
                if (!immediately) delay(FETCH_DELAY_MILLIS)
                fetchFor(current, center, area.radiusMeters)
            }
    }

    private suspend fun fetchFor(
        current: NewGameState,
        center: LatLon,
        radius: Long,
    ) = coroutineScope {
        when (current.game) {
            BuiltInGames.hideAndSeek -> {
                launch { load({ copy(stations = it) }) { wayfare.geoData.stations(center, radius) } }
                if (current.hideAndSeek.includeDistricts) {
                    launch { load({ copy(districts = it) }) { wayfare.geoData.regions(center, radius, DISTRICT_LEVEL) } }
                }
            }

            BuiltInGames.claimTheMap -> {
                launch {
                    val level = current.claimTheMap.adminLevel
                    load({ copy(regions = it) }) { wayfare.geoData.regions(center, radius, level) }
                }
            }

            else -> {
                Unit
            }
        }
    }

    private suspend fun <T> load(
        store: NewGameState.(Load<T>) -> NewGameState,
        fetch: suspend () -> T,
    ) {
        mutableState.update { it.store(Load.Loading) }
        val result =
            try {
                Load.Loaded(fetch())
            } catch (e: CancellationException) {
                throw e
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                Load.Failed("Could not load map data: ${e.message ?: "unknown error"}")
            }
        mutableState.update { it.store(result) }
    }

    companion object {
        private const val FETCH_DELAY_MILLIS = 800L
        private const val DISTRICT_LEVEL = 9

        /** The request that creates the game described by [state], or null if it is not ready. */
        internal fun requestOf(state: NewGameState): CreateGameRequest? {
            val game = state.game ?: return null
            val params =
                when (game) {
                    BuiltInGames.hideAndSeek -> hideAndSeekParams(state)
                    BuiltInGames.claimTheMap -> claimTheMapParams(state)
                    BuiltInGames.bingo -> bingoParams(state)
                    else -> null
                } ?: return null
            return CreateGameRequest(game.id, params, TeamDrafts.cleaned(state.teams))
        }

        private fun hideAndSeekParams(state: NewGameState) =
            state.hideAndSeek.let { settings ->
                val center = settings.area.center
                val stations = state.stations.valueOrNull
                if (center == null || stations == null) {
                    null
                } else {
                    GameSetup.hideAndSeek(
                        center = center,
                        radiusMeters = settings.area.radiusMeters,
                        stations = stations,
                        districts = if (settings.includeDistricts) state.districts.valueOrNull.orEmpty() else emptyList(),
                        zoneRadiusMeters = settings.zoneRadiusMeters.toLong(),
                        hidingMinutes = settings.hidingMinutes.toLong(),
                    )
                }
            }

        private fun claimTheMapParams(state: NewGameState) =
            state.claimTheMap.let { settings ->
                val center = settings.area.center
                val regions = state.regions.valueOrNull
                if (center == null || regions == null) null else GameSetup.claimTheMap(center, regions, settings.durationMinutes.toLong())
            }

        private fun bingoParams(state: NewGameState) =
            GameSetup.bingo(
                center = state.here,
                size = state.bingo.size,
                durationMinutes = state.bingo.durationMinutes.toLong(),
            )
    }
}

private fun NewGameState.withCenterIfUnset(center: LatLon): NewGameState =
    copy(
        here = center,
        hideAndSeek = hideAndSeek.copy(area = hideAndSeek.area.withCenterIfUnset(center)),
        claimTheMap = claimTheMap.copy(area = claimTheMap.area.withCenterIfUnset(center)),
    )

private fun PlayArea.withCenterIfUnset(center: LatLon): PlayArea = if (this.center == null) copy(center = center) else this
