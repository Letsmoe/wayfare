package dev.letsmoe.wayfare.session.store

import dev.letsmoe.wayfare.nostr.InMemoryOutboxStore
import dev.letsmoe.wayfare.nostr.NostrEvent
import dev.letsmoe.wayfare.nostr.OutboxStore
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** What this phone remembers about one game. [gameKey] is the 32-byte key from the invite. */
public data class GameRecord(
    val gameId: String,
    val gameKey: ByteArray,
    val relays: List<String>,
    val createdAt: Long,
    val name: String,
    val gameType: String,
    val phase: String,
) {
    override fun equals(other: Any?): Boolean =
        other is GameRecord &&
            gameId == other.gameId &&
            gameKey.contentEquals(other.gameKey) &&
            relays == other.relays &&
            createdAt == other.createdAt &&
            name == other.name &&
            gameType == other.gameType &&
            phase == other.phase

    override fun hashCode(): Int = gameId.hashCode()
}

/**
 * Everything a game needs to survive the app being killed: its signed events, team keys, relay
 * cursor, unsent events and which notifications were shown. Implemented with SQLDelight in the
 * app and in memory for tests.
 *
 * Key material is stored as given; the implementation must keep it encrypted at rest.
 */
public interface GameStore {
    public suspend fun games(): List<GameRecord>

    public suspend fun game(gameId: String): GameRecord?

    public suspend fun saveGame(record: GameRecord)

    public suspend fun deleteGame(gameId: String)

    /** Verified signed events of the game (both scopes), in no particular order. */
    public suspend fun events(gameId: String): List<NostrEvent>

    /** Adds events; ones already stored are ignored. */
    public suspend fun addEvents(
        gameId: String,
        events: List<NostrEvent>,
    )

    /** The key of each team this phone may read, by team id. */
    public suspend fun teamKeys(gameId: String): Map<String, ByteArray>

    public suspend fun saveTeamKey(
        gameId: String,
        teamId: String,
        key: ByteArray,
    )

    /** The newest relay timestamp (epoch seconds) this game has caught up to. */
    public suspend fun cursor(gameId: String): Long?

    public suspend fun saveCursor(
        gameId: String,
        epochSeconds: Long,
    )

    public suspend fun seenFeed(gameId: String): Set<String>

    public suspend fun markFeedSeen(
        gameId: String,
        ids: Collection<String>,
    )

    /** The queue of sealed events waiting to reach enough relays. */
    public fun outbox(gameId: String): OutboxStore
}

/** A [GameStore] that forgets everything when the process ends; for tests and the JVM tools. */
public class InMemoryGameStore : GameStore {
    private val records = mutableMapOf<String, GameRecord>()
    private val eventsByGame = mutableMapOf<String, LinkedHashMap<String, NostrEvent>>()
    private val keysByGame = mutableMapOf<String, MutableMap<String, ByteArray>>()
    private val cursors = mutableMapOf<String, Long>()
    private val seen = mutableMapOf<String, MutableSet<String>>()
    private val outboxes = mutableMapOf<String, OutboxStore>()
    private val lock = Mutex()

    override suspend fun games(): List<GameRecord> = lock.withLock { records.values.sortedByDescending { it.createdAt } }

    override suspend fun game(gameId: String): GameRecord? = lock.withLock { records[gameId] }

    override suspend fun saveGame(record: GameRecord): Unit = lock.withLock { records[record.gameId] = record }

    override suspend fun deleteGame(gameId: String): Unit =
        lock.withLock {
            records.remove(gameId)
            eventsByGame.remove(gameId)
            keysByGame.remove(gameId)
            cursors.remove(gameId)
            seen.remove(gameId)
            outboxes.remove(gameId)
        }

    override suspend fun events(gameId: String): List<NostrEvent> = lock.withLock { eventsByGame[gameId]?.values?.toList().orEmpty() }

    override suspend fun addEvents(
        gameId: String,
        events: List<NostrEvent>,
    ): Unit =
        lock.withLock {
            val stored = eventsByGame.getOrPut(gameId) { LinkedHashMap() }
            events.forEach { stored.getOrPut(it.id) { it } }
        }

    override suspend fun teamKeys(gameId: String): Map<String, ByteArray> = lock.withLock { keysByGame[gameId]?.toMap().orEmpty() }

    override suspend fun saveTeamKey(
        gameId: String,
        teamId: String,
        key: ByteArray,
    ): Unit = lock.withLock { keysByGame.getOrPut(gameId) { mutableMapOf() }[teamId] = key.copyOf() }

    override suspend fun cursor(gameId: String): Long? = lock.withLock { cursors[gameId] }

    override suspend fun saveCursor(
        gameId: String,
        epochSeconds: Long,
    ): Unit = lock.withLock { cursors[gameId] = epochSeconds }

    override suspend fun seenFeed(gameId: String): Set<String> = lock.withLock { seen[gameId]?.toSet().orEmpty() }

    override suspend fun markFeedSeen(
        gameId: String,
        ids: Collection<String>,
    ): Unit = lock.withLock { seen.getOrPut(gameId) { mutableSetOf() }.addAll(ids) }

    override fun outbox(gameId: String): OutboxStore = outboxes.getOrPut(gameId) { InMemoryOutboxStore() }
}
