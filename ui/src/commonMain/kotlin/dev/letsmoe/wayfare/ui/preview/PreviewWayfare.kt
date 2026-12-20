package dev.letsmoe.wayfare.ui.preview

import dev.letsmoe.wayfare.engine.Value
import dev.letsmoe.wayfare.games.BuiltInGames
import dev.letsmoe.wayfare.session.ActionResult
import dev.letsmoe.wayfare.session.CreateGameRequest
import dev.letsmoe.wayfare.session.GameSession
import dev.letsmoe.wayfare.session.GameSummary
import dev.letsmoe.wayfare.session.GeoData
import dev.letsmoe.wayfare.session.InvalidInviteException
import dev.letsmoe.wayfare.session.InviteLinks
import dev.letsmoe.wayfare.session.Place
import dev.letsmoe.wayfare.session.PlayArea
import dev.letsmoe.wayfare.session.Profile
import dev.letsmoe.wayfare.session.Region
import dev.letsmoe.wayfare.session.RegionLevel
import dev.letsmoe.wayfare.session.Station
import dev.letsmoe.wayfare.session.StationKind
import dev.letsmoe.wayfare.session.TeamDraft
import dev.letsmoe.wayfare.session.Wayfare
import dev.letsmoe.wayfare.session.model.ActionSpec
import dev.letsmoe.wayfare.session.model.GameScreen
import dev.letsmoe.wayfare.session.model.LatLon
import dev.letsmoe.wayfare.session.model.Phase
import dev.letsmoe.wayfare.session.model.PlayerInfo
import dev.letsmoe.wayfare.session.model.PlayerPosition
import dev.letsmoe.wayfare.session.model.TeamInfo
import dev.letsmoe.wayfare.ui.screens.settings.DefaultRelays
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

/**
 * An in-memory [Wayfare] with canned games, so screens can be previewed and tested without the
 * engine, a network or a phone. Nothing here runs rules: actions are only recorded.
 *
 * @param name the player's name; blank shows the first-run screen.
 * @param geoData where the new-game screens get stations and regions from.
 */
class PreviewWayfare(
    name: String = "Ana",
    override val geoData: GeoData = PreviewGeoData(),
) : Wayfare {
    override val profile = MutableStateFlow(Profile("p-ana", name))
    override val relays = MutableStateFlow(DefaultRelays)

    private val sessions = linkedMapOf<String, PreviewSession>()
    private val summaries = MutableStateFlow<List<GameSummary>>(emptyList())
    override val games: StateFlow<List<GameSummary>> = summaries

    /** Calls of `createGame`, `joinGame`, `setName` and `setRelays`, in order, for tests. */
    val calls = mutableListOf<String>()

    init {
        PreviewScreens.all.forEachIndexed { index, screen -> add(screen, createdAt = index.toLong()) }
    }

    override suspend fun setName(name: String) {
        calls += "setName: $name"
        profile.update { it.copy(name = name) }
    }

    override suspend fun setRelays(relays: List<String>) {
        calls += "setRelays: ${relays.joinToString()}"
        this.relays.value = relays
    }

    override suspend fun createGame(request: CreateGameRequest): String {
        calls += "createGame: ${request.gameType} with ${request.teams.size} teams"
        val game = BuiltInGames.all.firstOrNull { it.id == request.gameType }
        val teams =
            request.teams.mapIndexed { i, team ->
                TeamInfo(
                    team.id,
                    team.name,
                    team.color ?: PreviewScreens
                        .lobby()
                        .teams
                        .getOrNull(i)
                        ?.color,
                )
            }
        val lobby =
            PreviewScreens.lobby().copy(
                gameId = "preview-new-${sessions.size}",
                gameName = game?.name ?: "New game",
                teams = teams,
                players = emptyList(),
            )
        return add(lobby, createdAt = sessions.size.toLong()).gameId
    }

    override suspend fun joinGame(invite: String): String {
        calls += "joinGame: $invite"
        if ("invalid" in invite || invite.isBlank()) throw InvalidInviteException("This invite is not valid.")
        return sessions.keys.first()
    }

    override fun session(gameId: String): GameSession = sessions.getValue(gameId)

    override suspend fun removeGame(gameId: String) {
        sessions.remove(gameId)
        summaries.update { list -> list.filterNot { it.id == gameId } }
    }

    private fun add(
        screen: GameScreen,
        createdAt: Long,
    ): PreviewSession {
        val session = PreviewSession(screen)
        sessions[screen.gameId] = session
        val type = if (screen.gameName.startsWith("Bingo")) BuiltInGames.bingo else BuiltInGames.hideAndSeek
        summaries.update { listOf(GameSummary(screen.gameId, screen.gameName, type.id, createdAt, screen.phase.name.lowercase())) + it }
        return session
    }
}

/**
 * A running game whose screen is whatever it was given. Actions are recorded in [performed] and
 * answered with [result].
 */
class PreviewSession(
    initial: GameScreen,
    positions: List<PlayerPosition> = emptyList(),
    /** What `perform` and `start` return; set it to a refusal to see how screens show one. */
    var result: ActionResult = ActionResult.Done,
) : GameSession {
    override val gameId: String = initial.gameId
    private val current = MutableStateFlow<GameScreen?>(initial)
    override val screen: StateFlow<GameScreen?> = current
    override val positions: StateFlow<List<PlayerPosition>> = MutableStateFlow(positions.ifEmpty { defaultPositions() })
    override val invite =
        InviteLinks(
            "wayfare://join#preview-${initial.gameId}",
            "https://wayfare.example/join#preview-${initial.gameId}",
            "preview-${initial.gameId}",
        )

    /** The actions that were performed, as `name {args}`. */
    val performed = mutableListOf<String>()

    /** The teams the creator last set, for tests. */
    var teamsSet: List<TeamDraft> = emptyList()

    override suspend fun pickTeam(teamId: String) {
        performed += "pickTeam: $teamId"
        current.update { screen ->
            screen?.copy(
                myTeam = teamId,
                players = screen.players.map { player: PlayerInfo -> if (player.id == screen.me) player.copy(team = teamId) else player },
            )
        }
    }

    override suspend fun setTeams(teams: List<TeamDraft>) {
        teamsSet = teams
        current.update { screen -> screen?.copy(teams = teams.map { TeamInfo(it.id, it.name, it.color) }) }
    }

    override suspend fun start(): ActionResult {
        performed += "start"
        if (result == ActionResult.Done) current.update { it?.copy(phase = Phase.Running) }
        return result
    }

    override suspend fun perform(
        action: ActionSpec,
        args: Map<String, Value>,
    ): ActionResult {
        performed += "${action.action} ${args.entries.joinToString { "${it.key}=${it.value}" }}".trim()
        return result
    }

    override suspend fun attachPhoto(jpeg: ByteArray): Value = PreviewPhoto.eventBody

    override fun eventBody(eventId: String): Value? = PreviewPhoto.eventBody

    private fun defaultPositions() =
        listOf(
            PlayerPosition("p-ben", "team-1", LatLon(PreviewCenter.latE6 + 1_500, PreviewCenter.lonE6 - 2_000), 12, PREVIEW_NOW),
            PlayerPosition("p-caro", "team-2", LatLon(PreviewCenter.latE6 - 2_500, PreviewCenter.lonE6 + 3_000), 25, PREVIEW_NOW),
        )
}

/**
 * Stations and regions around the centre of the asked-for area. Takes a moment, like the real
 * thing, and can be told to fail so the error and retry UI can be seen.
 */
class PreviewGeoData(
    private val latencyMillis: Long = 300,
) : GeoData {
    /** The next this-many calls fail, like a busy server. */
    var failures: Int = 0

    /** The calls so far, as `stations: Rail, Tram` or `regions: 9`, for tests. */
    val calls = mutableListOf<String>()

    override suspend fun stations(
        area: PlayArea,
        kinds: Set<StationKind>,
    ): List<Station> {
        calls += "stations: ${kinds.joinToString { it.name }}"
        simulate()
        val center = area.center
        // Every other station is a tram stop, the rest are rail, so the kind filter has an effect.
        return (0 until STATION_COUNT)
            .map { i ->
                val stationKinds = if (i % 2 == 0) setOf(StationKind.Rail) else setOf(StationKind.Tram)
                Station("s$i", "Station $i", LatLon(center.latE6 + (i - 4) * 1_200L, center.lonE6 + (i % 3 - 1) * 2_500L), stationKinds)
            }.filter { station -> station.kinds.any { it in kinds } }
    }

    override suspend fun regionLevels(area: PlayArea): List<RegionLevel> {
        calls += "levels"
        simulate()
        return listOf(RegionLevel(4, "States"), RegionLevel(9, "Districts"), RegionLevel(10, "City districts"))
    }

    override suspend fun regions(
        area: PlayArea,
        level: Int,
    ): List<Region> {
        calls += "regions: $level"
        simulate()
        val center = area.center
        return (0 until REGION_COUNT).map { i ->
            val west = center.lonE6 + (i - 1) * 8_000L - 4_000
            val ring =
                listOf(
                    LatLon(center.latE6 - 5_000, west),
                    LatLon(center.latE6 - 5_000, west + 7_000),
                    LatLon(center.latE6 + 5_000, west + 7_000),
                    LatLon(center.latE6 + 5_000, west),
                )
            Region("r$level-$i", "Region $i", listOf(ring))
        }
    }

    /** A state, a city and a district, as squares around [point]; neither counted in [calls] nor failing. */
    override suspend fun placesAt(point: LatLon): List<Place> {
        delay(latencyMillis)
        return listOf(
            Triple(4, "Preview State", 1_500_000L),
            Triple(8, "Preview City", 150_000L),
            Triple(10, "Preview District", 30_000L),
        ).map { (level, name, half) ->
            val ring =
                listOf(
                    LatLon(point.latE6 - half, point.lonE6 - half),
                    LatLon(point.latE6 - half, point.lonE6 + half),
                    LatLon(point.latE6 + half, point.lonE6 + half),
                    LatLon(point.latE6 + half, point.lonE6 - half),
                )
            Place(RegionLevel(level, "Level $level"), Region("p$level", name, listOf(ring)))
        }
    }

    private suspend fun simulate() {
        delay(latencyMillis)
        if (failures > 0) {
            failures--
            error("Overpass answered 502 (capacity)")
        }
    }

    private companion object {
        const val STATION_COUNT = 9
        const val REGION_COUNT = 3
    }
}
