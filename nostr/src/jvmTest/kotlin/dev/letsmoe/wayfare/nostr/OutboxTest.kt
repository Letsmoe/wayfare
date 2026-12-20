package dev.letsmoe.wayfare.nostr

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

@OptIn(ExperimentalCoroutinesApi::class)
class OutboxTest {
    private val relays = listOf("a", "b", "c").map { FakeRelay("wss://$it.example") }
    private val network = FakeNetwork(*relays.toTypedArray())
    private val store = InMemoryOutboxStore()

    private fun TestScope.outbox(
        required: Int = 2,
        maxAge: kotlin.time.Duration = 3.days,
        sharedStore: OutboxStore = store,
    ): Outbox {
        val pool =
            RelayPool(relays.map { it.url }, network, backgroundScope, testConfig().copy(publishTimeout = 5.seconds))
        return Outbox(
            sharedStore,
            pool,
            requiredAcks = required,
            backoff = Backoff(2.seconds, 1.minutes, jitter = 0.0),
            maxAge = maxAge,
            nowMillis = { 1_000_000_000_000L + currentTime },
        )
    }

    private fun holders(event: NostrEvent) = relays.filter { event in it.storedEvents }

    @Test
    fun `an event leaves the queue once two relays have it`() =
        runTest {
            val outbox = outbox()
            val event = outerEvent(100)
            outbox.enqueue(event)

            outbox.flush()

            assertEquals(0, outbox.pendingCount())
            assertTrue(holders(event).size >= 2)
        }

    @Test
    fun `an event is kept and retried until enough relays have acknowledged it`() =
        runTest {
            relays[1].online = false
            relays[2].online = false
            val outbox = outbox()
            val event = outerEvent(100)
            outbox.enqueue(event)

            outbox.flush()
            assertEquals(1, outbox.pendingCount(), "one ack is not enough")
            assertEquals(listOf(relays[0]), holders(event))

            relays[1].online = true
            outbox.start(backgroundScope)
            delay(2.minutes)

            assertEquals(0, outbox.pendingCount())
            assertTrue(event in relays[1].storedEvents)
        }

    @Test
    fun `the required number of acknowledgements is capped at the number of relays`() =
        runTest {
            val single = RelayPool(listOf(relays[0].url), network, backgroundScope, testConfig())
            val outbox = Outbox(store, single, requiredAcks = 2, nowMillis = { 1_000_000_000_000L + currentTime })
            outbox.enqueue(outerEvent(100))

            outbox.flush()

            assertEquals(0, outbox.pendingCount())
        }

    @Test
    fun `a relay that rate limits is left alone for a while instead of being hammered`() =
        runTest {
            val limited = relays[0]
            limited.scriptReplies(*Array(100) { false to "rate-limited: slow down" })
            val outbox = outbox(required = 3)
            outbox.enqueue(outerEvent(100))
            outbox.enqueue(outerEvent(101))
            outbox.start(backgroundScope)

            delay(1.minutes)

            // Each pass tries the relay once (three sends with the connection's own retries), and the
            // outbox backs off 2 s, 4 s, 8 s ... between passes, so a minute allows only a handful.
            assertTrue(limited.eventMessagesReceived < 30, "sent ${limited.eventMessagesReceived} events in a minute")
            assertEquals(2, outbox.pendingCount(), "the third ack never came")
        }

    @Test
    fun `queued events survive a restart of the outbox through the store`() =
        runTest {
            relays.forEach { it.online = false }
            val first = outbox()
            val event = outerEvent(100)
            first.enqueue(event)
            first.flush()
            assertEquals(1, first.pendingCount())

            relays.forEach { it.online = true }
            val second = outbox(sharedStore = store)
            second.retryNow()
            second.flush()

            assertEquals(0, second.pendingCount())
            assertTrue(holders(event).size >= 2)
        }

    @Test
    fun `events that nobody accepted within the maximum age are dropped`() =
        runTest {
            relays.forEach { it.online = false }
            val outbox = outbox(maxAge = 1.days)
            outbox.enqueue(outerEvent(100))
            outbox.flush()
            assertEquals(1, outbox.pendingCount())

            delay(2.days)
            outbox.retryNow()
            outbox.flush()

            assertEquals(0, outbox.pendingCount())
        }

    @Test
    fun `a relay that permanently refuses an event is not asked again`() =
        runTest {
            relays[0].scriptReplies(*Array(100) { false to "blocked: no" })
            val outbox = outbox(required = 3)
            outbox.enqueue(outerEvent(100))
            outbox.start(backgroundScope)

            delay(1.minutes)

            assertEquals(1, relays[0].eventMessagesReceived)
        }
}
