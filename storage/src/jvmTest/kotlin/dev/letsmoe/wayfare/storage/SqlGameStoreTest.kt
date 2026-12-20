package dev.letsmoe.wayfare.storage

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import dev.letsmoe.wayfare.nostr.KeyPair
import dev.letsmoe.wayfare.nostr.NostrEvent
import dev.letsmoe.wayfare.session.store.GameRecord
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SqlGameStoreTest {
    /** Flips every byte, so a test can tell sealed from plain. */
    private val flipping =
        object : KeyCipher {
            override fun seal(plain: ByteArray) = ByteArray(plain.size) { (plain[it].toInt() xor 0xFF).toByte() }

            override fun open(sealed: ByteArray) = seal(sealed)
        }
    private val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
    private val store = SqlGameStore(driver, flipping)
    private val record = GameRecord("g1", ByteArray(32) { it.toByte() }, listOf("wss://a", "wss://b"), 5, "Hide and seek", "t", "lobby")

    private fun event(content: String) =
        NostrEvent.sign(KeyPair.generate(), createdAt = 1, kind = 4247, tags = emptyList(), content = content)

    @Test
    fun `a game and its key survive a round trip, and the key is stored sealed`() =
        runTest {
            store.saveGame(record)
            assertEquals(record, store.game("g1"))
            val raw =
                driver
                    .executeQuery(null, "SELECT game_key FROM game", { cursor ->
                        cursor.next()
                        app.cash.sqldelight.db.QueryResult
                            .Value(cursor.getBytes(0))
                    }, 0)
                    .value
            assertContentEquals(flipping.seal(record.gameKey), raw)
        }

    @Test
    fun `events are stored once and deleting a game removes everything`() =
        runTest {
            store.saveGame(record)
            val first = event("a")
            store.addEvents("g1", listOf(first, event("b")))
            store.addEvents("g1", listOf(first))
            assertEquals(2, store.events("g1").size)
            store.saveTeamKey("g1", "red", byteArrayOf(1, 2, 3))
            store.saveCursor("g1", 99)
            store.deleteGame("g1")
            assertEquals(0, store.events("g1").size)
            assertEquals(emptyMap(), store.teamKeys("g1"))
            assertNull(store.cursor("g1"))
        }

    @Test
    fun `the outbox remembers which relays acknowledged an event`() =
        runTest {
            val outbox = store.outbox("g1")
            val queued = event("x")
            outbox.add(queued, enqueuedAt = 10)
            outbox.markAcked(queued.id, "wss://a")
            outbox.markAcked(queued.id, "wss://b")
            assertEquals(setOf("wss://a", "wss://b"), outbox.pending().single().ackedRelays)
            outbox.remove(queued.id)
            assertEquals(emptyList(), outbox.pending())
        }

    @Test
    fun `opening the database again keeps its contents`() =
        runTest {
            store.saveGame(record)
            val reopened = SqlGameStore(driver, flipping)
            assertEquals(listOf(record), reopened.games())
        }
}
