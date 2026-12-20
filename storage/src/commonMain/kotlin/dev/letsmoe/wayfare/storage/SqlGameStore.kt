package dev.letsmoe.wayfare.storage

import app.cash.sqldelight.db.SqlDriver
import dev.letsmoe.wayfare.nostr.NostrEvent
import dev.letsmoe.wayfare.nostr.OutboxEntry
import dev.letsmoe.wayfare.nostr.OutboxStore
import dev.letsmoe.wayfare.session.store.GameRecord
import dev.letsmoe.wayfare.session.store.GameStore
import dev.letsmoe.wayfare.storage.db.WayfareDatabase
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Encrypts key material before it touches the database. The Android app implements it with a key
 * in the Android Keystore, so a copied database file does not reveal game or team keys.
 */
public interface KeyCipher {
    public fun seal(plain: ByteArray): ByteArray

    public fun open(sealed: ByteArray): ByteArray

    /** For tests and tools: stores keys as they are. */
    public object None : KeyCipher {
        override fun seal(plain: ByteArray): ByteArray = plain

        override fun open(sealed: ByteArray): ByteArray = sealed
    }
}

/**
 * [GameStore] on SQLite. One lock serialises access: the queries are tiny, and SQLite on Android
 * prefers one writer anyway.
 */
public class SqlGameStore(
    driver: SqlDriver,
    private val cipher: KeyCipher,
) : GameStore {
    private val queries = WayfareDatabase(driver).wayfareQueries
    private val lock = Mutex()

    init {
        // Every table is created with IF NOT EXISTS, so this is safe on each start.
        WayfareDatabase.Schema.create(driver)
    }

    override suspend fun games(): List<GameRecord> = lock.withLock { queries.games().executeAsList().map { it.toRecord() } }

    override suspend fun game(gameId: String): GameRecord? = lock.withLock { queries.gameById(gameId).executeAsOneOrNull()?.toRecord() }

    override suspend fun saveGame(record: GameRecord): Unit =
        lock.withLock {
            queries.upsertGame(
                record.gameId,
                cipher.seal(record.gameKey),
                record.relays.joinToString("\n"),
                record.createdAt,
                record.name,
                record.gameType,
                record.phase,
            )
        }

    override suspend fun deleteGame(gameId: String): Unit = lock.withLock { queries.deleteGame(gameId) }

    override suspend fun events(gameId: String): List<NostrEvent> =
        lock.withLock { queries.events(gameId).executeAsList().map { NostrEvent.fromJson(it) } }

    override suspend fun addEvents(
        gameId: String,
        events: List<NostrEvent>,
    ): Unit =
        lock.withLock {
            queries.transaction { events.forEach { queries.insertEvent(gameId, it.id, it.toJson()) } }
        }

    override suspend fun teamKeys(gameId: String): Map<String, ByteArray> =
        lock.withLock { queries.teamKeys(gameId).executeAsList().associate { it.team_id to cipher.open(it.key_material) } }

    override suspend fun saveTeamKey(
        gameId: String,
        teamId: String,
        key: ByteArray,
    ): Unit = lock.withLock { queries.upsertTeamKey(gameId, teamId, cipher.seal(key)) }

    override suspend fun cursor(gameId: String): Long? = lock.withLock { queries.cursorOf(gameId).executeAsOneOrNull() }

    override suspend fun saveCursor(
        gameId: String,
        epochSeconds: Long,
    ): Unit = lock.withLock { queries.upsertCursor(gameId, epochSeconds) }

    override suspend fun seenFeed(gameId: String): Set<String> = lock.withLock { queries.seenFeed(gameId).executeAsList().toSet() }

    override suspend fun markFeedSeen(
        gameId: String,
        ids: Collection<String>,
    ): Unit = lock.withLock { queries.transaction { ids.forEach { queries.insertSeen(gameId, it) } } }

    override fun outbox(gameId: String): OutboxStore = SqlOutbox(gameId)

    private inner class SqlOutbox(
        private val gameId: String,
    ) : OutboxStore {
        override suspend fun add(
            event: NostrEvent,
            enqueuedAt: Long,
        ): Unit = lock.withLock { queries.insertOutbox(gameId, event.id, event.toJson(), enqueuedAt) }

        override suspend fun pending(): List<OutboxEntry> =
            lock.withLock {
                queries.outboxEntries(gameId).executeAsList().map {
                    OutboxEntry(
                        NostrEvent.fromJson(it.json),
                        it.enqueued_at,
                        it.acked_relays
                            .split('\n')
                            .filter(String::isNotEmpty)
                            .toSet(),
                    )
                }
            }

        override suspend fun markAcked(
            eventId: String,
            relayUrl: String,
        ): Unit =
            lock.withLock {
                val current = queries.ackedRelays(gameId, eventId).executeAsOneOrNull() ?: return@withLock
                val relays = current.split('\n').filter(String::isNotEmpty).toSet() + relayUrl
                queries.setAckedRelays(relays.joinToString("\n"), gameId, eventId)
            }

        override suspend fun remove(eventId: String): Unit = lock.withLock { queries.deleteOutbox(gameId, eventId) }
    }

    private fun dev.letsmoe.wayfare.storage.db.Game.toRecord(): GameRecord =
        GameRecord(
            gameId = game_id,
            gameKey = cipher.open(game_key),
            relays = relays.split('\n').filter(String::isNotEmpty),
            createdAt = created_at,
            name = name,
            gameType = game_type,
            phase = phase,
        )
}
