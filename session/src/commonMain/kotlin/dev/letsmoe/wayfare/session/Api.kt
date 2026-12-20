package dev.letsmoe.wayfare.session

import dev.letsmoe.wayfare.engine.Value
import dev.letsmoe.wayfare.session.model.ActionSpec
import dev.letsmoe.wayfare.session.model.GameScreen
import dev.letsmoe.wayfare.session.model.PlayerPosition
import kotlinx.coroutines.flow.StateFlow

/**
 * What the UI needs from the app's core. The UI depends only on these interfaces, so it can run
 * against a fake in previews and tests, and the core can change underneath it.
 */
public interface Wayfare {
    /** This phone's player identity and display name. */
    public val profile: StateFlow<Profile>

    /** Games stored on this phone, most recent first. */
    public val games: StateFlow<List<GameSummary>>

    /** The relays used for new games, editable in settings. */
    public val relays: StateFlow<List<String>>

    /** Stations and districts for setting up a new game. */
    public val geoData: GeoData

    public suspend fun setName(name: String)

    public suspend fun setRelays(relays: List<String>)

    /** Creates a game, joins it as its first player and returns its id. */
    public suspend fun createGame(request: CreateGameRequest): String

    /** Joins the game behind an invite link or code; returns its id. Throws [InvalidInviteException]. */
    public suspend fun joinGame(invite: String): String

    /** The running session of a stored game. */
    public fun session(gameId: String): GameSession

    /** Forgets a game on this phone. Other players keep it. */
    public suspend fun removeGame(gameId: String)
}

public data class Profile(
    val playerId: String,
    val name: String,
)

public data class GameSummary(
    val id: String,
    val name: String,
    val gameType: String,
    val createdAt: Long,
    val phase: String,
)

/** A new game: which rules, their parameters, and the teams to offer in the lobby. */
public data class CreateGameRequest(
    val gameType: String,
    val params: Value.Table,
    val teams: List<TeamDraft>,
)

public data class TeamDraft(
    val id: String,
    val name: String,
    val color: String? = null,
)

public class InvalidInviteException(
    message: String,
    cause: Throwable? = null,
) : Exception(message, cause)

/** One game on this phone: its live screen, and what the player can do in it. */
public interface GameSession {
    public val gameId: String

    /** The current screen, or null until the game's first events are loaded. */
    public val screen: StateFlow<GameScreen?>

    /** Live positions of other players this phone may see. */
    public val positions: StateFlow<List<PlayerPosition>>

    /** The invite to share: `wayfare://join#…`, a web link, and the text to put in a QR code. */
    public val invite: InviteLinks

    public suspend fun pickTeam(teamId: String)

    public suspend fun setTeams(teams: List<TeamDraft>)

    public suspend fun start(): ActionResult

    /**
     * Performs a game action. [args] are the filled form fields, merged over the action's preset
     * arguments. The current location is attached if the action needs it.
     */
    public suspend fun perform(
        action: ActionSpec,
        args: Map<String, Value> = emptyMap(),
    ): ActionResult

    /** Attaches a photo for a photo field: returns the value to put in the form. */
    public suspend fun attachPhoto(jpeg: ByteArray): Value

    /** The body of a logged event, to show a photo a claim or answer refers to. */
    public fun eventBody(eventId: String): Value?
}

public data class InviteLinks(
    val appLink: String,
    val webLink: String,
    val code: String,
)

/** What happened to an action on this phone, right away. Later events can still change it. */
public sealed interface ActionResult {
    public data object Done : ActionResult

    public data class Refused(
        val reason: String,
    ) : ActionResult

    /** The phone could not act: no location yet, no team key yet, ... */
    public data class Unavailable(
        val reason: String,
    ) : ActionResult
}
