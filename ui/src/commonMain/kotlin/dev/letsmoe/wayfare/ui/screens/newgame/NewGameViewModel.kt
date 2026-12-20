package dev.letsmoe.wayfare.ui.screens.newgame

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.letsmoe.wayfare.engine.Value
import dev.letsmoe.wayfare.games.BuiltInGame
import dev.letsmoe.wayfare.games.BuiltInGames
import dev.letsmoe.wayfare.session.CreateGameRequest
import dev.letsmoe.wayfare.session.GameSetup
import dev.letsmoe.wayfare.session.Place
import dev.letsmoe.wayfare.session.PlayArea
import dev.letsmoe.wayfare.session.Region
import dev.letsmoe.wayfare.session.RegionLevel
import dev.letsmoe.wayfare.session.Station
import dev.letsmoe.wayfare.session.TeamDraft
import dev.letsmoe.wayfare.session.Wayfare
import dev.letsmoe.wayfare.session.model.LatLon
import dev.letsmoe.wayfare.ui.platform.Platform
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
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
    val race: RaceSettings = RaceSettings(),
    val stations: Load<List<Station>> = Load.Idle,
    /** The region levels of the play area; both games that use regions share them, as only one is being set up. */
    val regionLevels: Load<List<RegionLevel>> = Load.Idle,
    /** The regions of the chosen level: the districts of hide and seek, or what claim the map claims. */
    val regions: Load<List<Region>> = Load.Idle,
    /** The places [placesAround] lies in: the ready-made play areas. */
    val places: Load<List<Place>> = Load.Idle,
    /** Where [places] were looked up: the phone's location, or a point the player chose. */
    val placesAround: LatLon? = null,
    val teams: List<TeamDraft> = TeamDrafts.initial(),
    val creating: Boolean = false,
    val error: String? = null,
    /** The phone's location when the screen opened, if known: the default centre and bingo's anchor. */
    val here: LatLon? = null,
) {
    /** The shape of the chosen game, if it has a play area and the player has finished entering it. */
    val area: PlayArea?
        get() =
            when (game) {
                BuiltInGames.hideAndSeek -> hideAndSeek.area.area

                BuiltInGames.claimTheMap -> claimTheMap.area.area

                // A preset has an area of its own, which does not depend on what was drawn before.
                BuiltInGames.race -> race.preset?.area ?: race.area.area

                else -> null
            }

    /** The region level in use: the player's choice, or the default of what the area offers. */
    val regionLevel: Int?
        get() {
            fixedRegionLevel?.let { return it }
            val levels = regionLevels.valueOrNull ?: return null
            val chosen =
                when (game) {
                    BuiltInGames.hideAndSeek -> hideAndSeek.districtLevel
                    BuiltInGames.race -> race.regionLevel
                    else -> claimTheMap.regionLevel
                }
            return RegionLevels.effective(chosen, levels, area?.spanMeters)
        }

    /** The level a race preset is made of; the player does not choose it. */
    val fixedRegionLevel: Int? get() = if (game == BuiltInGames.race) race.preset?.level else null

    /** The zones, finish and start of the race being set up; see [RaceSetup]. */
    val raceSetup: RaceSetup get() = RaceSetup.of(race, regions.valueOrNull.orEmpty(), here)

    /** Whether the setup form is complete enough to go on to the teams. */
    val canContinue: Boolean
        get() =
            when (game) {
                BuiltInGames.hideAndSeek -> {
                    area != null &&
                        stations.valueOrNull?.isNotEmpty() == true &&
                        (!hideAndSeek.includeDistricts || regions is Load.Loaded)
                }

                BuiltInGames.claimTheMap -> {
                    area != null && regions.valueOrNull?.let(claimTheMap::claimable)?.isNotEmpty() == true
                }

                BuiltInGames.race -> {
                    area != null && raceSetup.isReady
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
 * map data can be slow and fail, so it starts a moment after the last change and can be retried.
 * Stations and regions are fetched independently, so changing the station kinds does not reload
 * the regions and the other way round.
 */
class NewGameViewModel(
    private val wayfare: Wayfare,
    platform: Platform,
) : ViewModel() {
    private val mutableState = MutableStateFlow(NewGameState())
    val state: StateFlow<NewGameState> = mutableState

    private var stationsJob: Job? = null
    private var placesJob: Job? = null
    private var regionsJob: Job? = null

    /** The area [NewGameState.regionLevels] were fetched for; the levels are fetched again for another area. */
    private var levelsArea: PlayArea? = null

    init {
        // Start the circle at the phone's location, unless the player has already chosen one.
        viewModelScope.launch {
            val here = platform.currentLocation.filterNotNull().first()
            mutableState.update { it.withCenterIfUnset(here) }
            if (mutableState.value.placesAround == null) lookUpPlaces(here)
            refetch()
        }
    }

    /** Finds the places [point] lies in, and starts both games on the default among them. */
    fun lookUpPlaces(point: LatLon) {
        placesJob?.cancel()
        mutableState.update { it.copy(placesAround = point) }
        placesJob =
            viewModelScope.launch {
                val result = load({ copy(places = it) }) { wayfare.geoData.placesAt(point) }
                val places = result.valueOrNull ?: return@launch
                val before = mutableState.value.area
                mutableState.update {
                    it.copy(
                        hideAndSeek = it.hideAndSeek.copy(area = it.hideAndSeek.area.withDefaultPlace(places)),
                        claimTheMap = it.claimTheMap.copy(area = it.claimTheMap.area.withDefaultPlace(places)),
                        race = it.race.copy(area = it.race.area.withDefaultPlace(places)),
                    )
                }
                if (mutableState.value.area != before) refetch(immediately = true)
            }
    }

    fun pickGame(game: BuiltInGame) {
        // The fetched data belongs to the previous game's area.
        mutableState.update { it.copy(game = game, error = null, stations = Load.Idle, regionLevels = Load.Idle, regions = Load.Idle) }
        levelsArea = null
        refetch(immediately = true)
    }

    fun updateHideAndSeek(change: (HideAndSeekSettings) -> HideAndSeekSettings) {
        val before = mutableState.value.hideAndSeek
        mutableState.update { it.copy(hideAndSeek = change(it.hideAndSeek)) }
        val after = mutableState.value.hideAndSeek
        when {
            before.area.area != after.area.area -> {
                refetch()
            }

            else -> {
                if (before.stationKinds != after.stationKinds) refetchStations(immediately = false)
                if (before.includeDistricts != after.includeDistricts || before.districtLevel != after.districtLevel) {
                    refetchRegions(immediately = true)
                }
            }
        }
    }

    fun updateClaimTheMap(change: (ClaimTheMapSettings) -> ClaimTheMapSettings) {
        val before = mutableState.value.claimTheMap
        mutableState.update { it.copy(claimTheMap = change(it.claimTheMap)) }
        val after = mutableState.value.claimTheMap
        when {
            before.area.area != after.area.area -> refetch()
            before.regionLevel != after.regionLevel -> refetchRegions(immediately = true)
        }
    }

    fun updateRace(change: (RaceSettings) -> RaceSettings) {
        val before = mutableState.value
        mutableState.update { it.copy(race = change(it.race)) }
        val after = mutableState.value
        when {
            before.race.preset != after.race.preset -> {
                // Regions fetched for the old source are not the new one's zones.
                mutableState.update { it.copy(regions = Load.Idle) }
                refetchRegions(immediately = true)
            }

            before.race.area.area != after.race.area.area -> {
                refetch()
            }

            before.race.regionLevel != after.race.regionLevel -> {
                refetchRegions(immediately = true)
            }
        }
    }

    fun updateBingo(change: (BingoSettings) -> BingoSettings) = mutableState.update { it.copy(bingo = change(it.bingo)) }

    fun retry() {
        levelsArea = null
        val state = mutableState.value
        if (state.places is Load.Failed && state.placesAround != null) lookUpPlaces(state.placesAround)
        refetch(immediately = true)
    }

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
        refetchStations(immediately)
        refetchRegions(immediately)
    }

    private fun refetchStations(immediately: Boolean) {
        stationsJob?.cancel()
        if (mutableState.value.game != BuiltInGames.hideAndSeek) return
        stationsJob =
            viewModelScope.launch {
                // Wait for the player to stop dragging the radius or tapping chips before asking.
                if (!immediately) delay(FETCH_DELAY_MILLIS)
                val current = mutableState.value
                val area = current.area
                val kinds = current.hideAndSeek.stationKinds
                if (area == null) {
                    mutableState.update { it.copy(stations = Load.Idle) }
                } else if (kinds.isEmpty()) {
                    // Nothing to ask for: the data source may read an empty set as "any".
                    mutableState.update { it.copy(stations = Load.Loaded(emptyList())) }
                } else {
                    load({ copy(stations = it) }) { wayfare.geoData.stations(area, kinds) }
                }
            }
    }

    private fun refetchRegions(immediately: Boolean) {
        regionsJob?.cancel()
        if (!usesRegions(mutableState.value)) return
        regionsJob =
            viewModelScope.launch {
                if (!immediately) delay(FETCH_DELAY_MILLIS)
                val area = mutableState.value.area
                if (area == null) {
                    mutableState.update { it.copy(regionLevels = Load.Idle, regions = Load.Idle) }
                    levelsArea = null
                    return@launch
                }
                // A preset knows its level; the other cases look at what the area offers.
                if (mutableState.value.fixedRegionLevel == null && levelsFor(area) == null) return@launch
                val level = mutableState.value.regionLevel
                if (level == null) {
                    // The area has no regions at any level.
                    mutableState.update { it.copy(regions = Load.Loaded(emptyList())) }
                } else {
                    load({ copy(regions = it) }) { wayfare.geoData.regions(area, level) }
                }
            }
    }

    /** The levels of [area], from the state if they were fetched for it, null if fetching them failed. */
    private suspend fun levelsFor(area: PlayArea): List<RegionLevel>? {
        val loaded = mutableState.value.regionLevels.valueOrNull
        if (loaded != null && levelsArea == area) return loaded
        val result = load({ copy(regionLevels = it) }) { wayfare.geoData.regionLevels(area) }
        if (result is Load.Loaded) levelsArea = area else mutableState.update { it.copy(regions = Load.Idle) }
        return result.valueOrNull
    }

    private suspend fun <T> load(
        store: NewGameState.(Load<T>) -> NewGameState,
        fetch: suspend () -> T,
    ): Load<T> {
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
        return result
    }

    companion object {
        private const val FETCH_DELAY_MILLIS = 800L

        /** Whether the game being set up needs regions: claim the map always, hide and seek with districts. */
        private fun usesRegions(state: NewGameState): Boolean =
            when (state.game) {
                BuiltInGames.hideAndSeek -> state.hideAndSeek.includeDistricts
                BuiltInGames.claimTheMap, BuiltInGames.race -> true
                else -> false
            }

        /** The request that creates the game described by [state], or null if it is not ready. */
        internal fun requestOf(state: NewGameState): CreateGameRequest? {
            val game = state.game ?: return null
            val params =
                when (game) {
                    BuiltInGames.hideAndSeek -> hideAndSeekParams(state)
                    BuiltInGames.claimTheMap -> claimTheMapParams(state)
                    BuiltInGames.race -> raceParams(state)
                    BuiltInGames.bingo -> bingoParams(state)
                    else -> null
                } ?: return null
            return CreateGameRequest(game.id, params, TeamDrafts.cleaned(state.teams))
        }

        private fun hideAndSeekParams(state: NewGameState) =
            state.hideAndSeek.let { settings ->
                val area = state.area
                val stations = state.stations.valueOrNull
                if (area == null || stations == null) {
                    null
                } else {
                    GameSetup.hideAndSeek(
                        area = area,
                        stations = stations,
                        districts = if (settings.includeDistricts) state.regions.valueOrNull.orEmpty() else emptyList(),
                        zoneRadiusMeters = settings.zoneRadiusMeters.toLong(),
                        hidingMinutes = settings.hidingMinutes.toLong(),
                    )
                }
            }

        private fun claimTheMapParams(state: NewGameState) =
            state.claimTheMap.let { settings ->
                val area = state.area
                val regions = state.regions.valueOrNull?.let(settings::claimable)
                if (area == null || regions == null) null else GameSetup.claimTheMap(area, regions, settings.durationMinutes.toLong())
            }

        private fun raceParams(state: NewGameState): Value.Table? {
            val setup = state.raceSetup
            val finishZone = setup.finishZone ?: return null
            val finish = setup.finish ?: return null
            if (state.area == null || !setup.isReady) return null
            return GameSetup.race(
                zones = setup.zones.zones,
                finishZone = finishZone,
                finish = finish.position,
                finishRadiusMeters = state.race.finishRadiusMeters.toLong(),
                start = setup.start?.position,
                startName = setup.start?.name,
                finishName = finish.name,
                durationMinutes = state.race.durationMinutes.toLong(),
                deck = state.race.deck.id,
            )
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
        race = race.copy(area = race.area.withCenterIfUnset(center)),
    )
