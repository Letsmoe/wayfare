package dev.letsmoe.wayfare.session

import dev.letsmoe.wayfare.engine.ScriptHostFactory
import dev.letsmoe.wayfare.games.BuiltInGames
import dev.letsmoe.wayfare.nostr.GameKeys
import dev.letsmoe.wayfare.nostr.Invite
import dev.letsmoe.wayfare.nostr.InviteFormatException
import dev.letsmoe.wayfare.nostr.KeyPair
import dev.letsmoe.wayfare.nostr.RelayTransport
import dev.letsmoe.wayfare.session.store.GameRecord
import dev.letsmoe.wayfare.session.store.GameStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * The app's core: the player's identity and settings, the stored games, and a live
 * [LiveGameSession] for each game in use. The Android app builds one of these at startup.
 *
 * Call [load] once before using it.
 */
public class WayfareCore(
    private val settings: Settings,
    private val store: GameStore,
    private val services: DeviceServices,
    private val scripts: ScriptHostFactory,
    private val transport: RelayTransport,
    override val geoData: GeoData,
    private val webLinkBase: String = DEFAULT_WEB_LINK_BASE,
) : Wayfare {
    private lateinit var identity: KeyPair
    private val profileFlow = MutableStateFlow(Profile("", ""))
    private val gamesFlow = MutableStateFlow<List<GameSummary>>(emptyList())
    private val relaysFlow = MutableStateFlow(DEFAULT_RELAYS)
    private val sessions = mutableMapOf<String, LiveGameSession>()
    private var records = emptyMap<String, GameRecord>()
    private val lock = Mutex()
    private val background = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override val profile: StateFlow<Profile> get() = profileFlow
    override val games: StateFlow<List<GameSummary>> get() = gamesFlow
    override val relays: StateFlow<List<String>> get() = relaysFlow

    /** Loads or creates the identity and reads the stored games. */
    public suspend fun load() {
        identity =
            settings.identityKey()?.let { KeyPair.fromSecret(it) }
                ?: KeyPair.generate().also { settings.saveIdentityKey(it.secretKey) }
        profileFlow.value = Profile(identity.publicKeyHex, settings.name().orEmpty())
        relaysFlow.value = settings.relays() ?: DEFAULT_RELAYS
        refreshGames()
    }

    /** Starts sessions for every game that is not finished, so they sync in the background. */
    public suspend fun resumeActiveGames() {
        store.games().filter { it.phase != "finished" }.forEach { open(it) }
    }

    /** Whether any stored game still needs the phone to stay connected (and track location). */
    public suspend fun hasActiveGames(): Boolean = store.games().any { it.phase == "lobby" || it.phase == "running" || it.phase == "new" }

    override suspend fun setName(name: String) {
        settings.saveName(name.trim())
        profileFlow.value = profileFlow.value.copy(name = name.trim())
    }

    override suspend fun setRelays(relays: List<String>) {
        val cleaned = relays.map { it.trim() }.filter { it.startsWith("wss://") || it.startsWith("ws://") }.distinct()
        settings.saveRelays(cleaned)
        relaysFlow.value = cleaned
    }

    override suspend fun createGame(request: CreateGameRequest): String {
        val game = BuiltInGames.all.firstOrNull { it.id == request.gameType } ?: error("unknown game ${request.gameType}")
        val gameKey = KeyPair.generate().secretKey
        val record =
            GameRecord(
                gameId = GameKeys.fromSecret(gameKey).gameId,
                gameKey = gameKey,
                relays = relaysFlow.value,
                createdAt = services.now(),
                name = game.name,
                gameType = game.id,
                phase = "lobby",
            )
        store.saveGame(record)
        val session = open(record)
        session.publishGenesis(BuiltInGames.definition(game, request.params), request.teams)
        refreshGames()
        return record.gameId
    }

    override suspend fun joinGame(invite: String): String {
        val decoded =
            try {
                Invite.decode(invite.trim())
            } catch (error: InviteFormatException) {
                throw InvalidInviteException(error.message ?: "this is not a Wayfare invite", error)
            }
        if (decoded.isExpired(services.now() / MILLIS)) throw InvalidInviteException("this invite has expired")
        val gameId = GameKeys.fromSecret(decoded.gameSecret).gameId
        val existing = store.game(gameId)
        if (existing == null) {
            val record =
                GameRecord(
                    gameId = gameId,
                    gameKey = decoded.gameSecret,
                    relays = decoded.relays.ifEmpty { relaysFlow.value },
                    // The game started before this phone saw it; catch-up starts from the invite's relays' history.
                    createdAt = services.now() - JOIN_LOOKBACK_MS,
                    name = "Joining…",
                    gameType = "",
                    phase = "new",
                )
            store.saveGame(record)
            open(record)
            refreshGames()
        }
        return gameId
    }

    /** The session of a stored game; one that is not open yet connects in the background. */
    override fun session(gameId: String): GameSession {
        sessions[gameId]?.let { return it }
        val record = checkNotNull(records[gameId]) { "no game $gameId" }
        val session = newSession(record)
        sessions[gameId] = session
        background.launch { session.connect() }
        return session
    }

    /** The session of a stored game, starting it if needed. */
    public suspend fun open(gameId: String): GameSession = open(checkNotNull(store.game(gameId)) { "no game $gameId" })

    override suspend fun removeGame(gameId: String) {
        lock.withLock { sessions.remove(gameId) }?.stop()
        store.deleteGame(gameId)
        refreshGames()
    }

    private suspend fun open(record: GameRecord): LiveGameSession {
        lock.withLock { sessions[record.gameId] }?.let { return it }
        val session = newSession(record)
        lock.withLock { sessions[record.gameId] = session }
        session.connect()
        return session
    }

    private fun newSession(record: GameRecord): LiveGameSession =
        LiveGameSession(
                record = record,
                identity = identity,
                playerName = { profileFlow.value.name.ifBlank { "Player" } },
                store = store,
                services = services,
                scripts = scripts,
                transport = transport,
                webLinkBase = webLinkBase,
            onRecordChanged = { refreshGames() },
        )

    private suspend fun refreshGames() {
        val stored = store.games()
        records = stored.associateBy { it.gameId }
        gamesFlow.value = stored.map { GameSummary(it.gameId, it.name, it.gameType, it.createdAt, it.phase) }
    }

    public companion object {
        /** Public relays used for new games; see ARCHITECTURE.md §4. */
        public val DEFAULT_RELAYS: List<String> =
            listOf(
                "wss://relay.damus.io",
                "wss://nos.lol",
                "wss://relay.primal.net",
                "wss://offchain.pub",
                "wss://relay.ditto.pub",
                "wss://relay.nostr.net",
            )

        /** The static page that opens invites in the app (served by GitHub Pages from docs/site). */
        public const val DEFAULT_WEB_LINK_BASE: String = "https://letsmoe.github.io/wayfare"

        private const val MILLIS = 1000L

        /** How far back a joining phone looks for the game's history. */
        private const val JOIN_LOOKBACK_MS = 7L * 24 * 3600 * 1000
    }
}
