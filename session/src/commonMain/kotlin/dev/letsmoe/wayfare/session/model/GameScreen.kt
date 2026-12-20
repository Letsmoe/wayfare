package dev.letsmoe.wayfare.session.model

/** Everything the game screen shows, for one player at one moment. */
public data class GameScreen(
    val gameId: String,
    val gameName: String,
    val phase: Phase,
    val now: Long,
    val me: String,
    val myTeam: String?,
    val creator: String?,
    val players: List<PlayerInfo>,
    val teams: List<TeamInfo>,
    val widgets: List<Widget>,
    val feed: List<FeedEntry>,
    val result: GameResult?,
    val share: SharePolicy,
    val connection: ConnectionState = ConnectionState(),
    /** Things that changed because late events rewrote the past; shown once, then cleared. */
    val corrections: List<String> = emptyList(),
) {
    public fun teamName(id: String?): String = teams.firstOrNull { it.id == id }?.name ?: id.orEmpty()

    public fun playerName(id: String?): String = players.firstOrNull { it.id == id }?.name ?: id.orEmpty().take(8)
}

public enum class Phase { New, Lobby, Running, Finished }

public data class PlayerInfo(
    val id: String,
    val name: String,
    val team: String?,
)

public data class TeamInfo(
    val id: String,
    val name: String,
    val color: String?,
)

public data class FeedEntry(
    val id: String,
    val time: Long,
    val title: String?,
    val text: String,
    val kind: String,
)

public data class GameResult(
    val winner: String?,
)

/** Whom this phone sends its live position to, decided by the game. */
public data class SharePolicy(
    val mode: Mode,
    val everyMillis: Long?,
    val to: Audience,
) {
    public enum class Mode { Always, Interval, Hidden }

    public enum class Audience { Team, All }

    public companion object {
        public val Hidden: SharePolicy = SharePolicy(Mode.Hidden, null, Audience.Team)
    }
}

/** How well this phone is connected to the game. */
public data class ConnectionState(
    val relaysConnected: Int = 0,
    val relaysTotal: Int = 0,
    val unsentEvents: Int = 0,
    val lastReceivedAt: Long? = null,
)

/** A live position of another player, from presence messages. */
public data class PlayerPosition(
    val player: String,
    val team: String?,
    val position: LatLon,
    val accuracyMeters: Long,
    val at: Long,
)
