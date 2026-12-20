package dev.letsmoe.wayfare.nostr

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

@OptIn(ExperimentalCoroutinesApi::class)
class RelayPoolTest {
    private val a = FakeRelay("wss://a.example")
    private val b = FakeRelay("wss://b.example")
    private val network = FakeNetwork(a, b)

    private fun kotlinx.coroutines.test.TestScope.pool(
        config: RelayConfig = testConfig(),
        vararg relays: FakeRelay = arrayOf(a, b),
    ) = RelayPool(relays.map { it.url }, network, backgroundScope, config)

    @Test
    fun `publishing reaches every relay and reports each acknowledgement`() =
        runTest {
            val event = outerEvent(100)
            val result = pool().publish(event)

            assertEquals(setOf(a.url, b.url), result.acceptedBy)
            assertEquals(2, result.acceptedCount)
            assertEquals(listOf(event), a.storedEvents)
            assertEquals(listOf(event), b.storedEvents)
        }

    @Test
    fun `publishing an event a relay already has counts as success`() =
        runTest {
            val pool = pool()
            val event = outerEvent(100)
            pool.publish(event)

            val again = pool.publish(event)

            assertEquals(2, again.acceptedCount)
            assertEquals(1, a.storedEvents.size)
        }

    @Test
    fun `a duplicate reply is success even when the relay marks it as not accepted`() =
        runTest {
            a.scriptReplies(false to "duplicate: already have this event")
            val result = pool().publish(outerEvent(100))

            assertEquals(setOf(a.url, b.url), result.acceptedBy)
        }

    @Test
    fun `a relay that refuses an event is reported while the others still accept it`() =
        runTest {
            a.scriptReplies(false to "blocked: not on the allow list")
            val result = pool().publish(outerEvent(100))

            assertEquals(RelayOutcome.Rejected("blocked: not on the allow list"), result.outcomes[a.url])
            assertEquals(setOf(b.url), result.acceptedBy)
        }

    @Test
    fun `a relay that is down is reported unavailable and the others carry on`() =
        runTest {
            a.online = false
            val result = pool().publish(outerEvent(100))

            assertIs<RelayOutcome.Unavailable>(result.outcomes[a.url])
            assertEquals(setOf(b.url), result.acceptedBy)
        }

    @Test
    fun `a relay that rate limits is waited out with growing delays and then succeeds`() =
        runTest {
            a.scriptReplies(false to "rate-limited: slow down", false to "rate-limited: slow down")
            val result = pool().publish(outerEvent(100))

            assertEquals(2, result.acceptedCount)
            // Two refusals cost the 2 s and then 4 s rate-limit backoff before the third attempt got through.
            assertTrue(currentTime >= 6_000, "took only $currentTime ms")
            assertEquals(3, a.eventMessagesReceived)
        }

    @Test
    fun `a relay that keeps rate limiting is reported as rate limited after the retries`() =
        runTest {
            a.scriptReplies(*Array(10) { false to "rate-limited: slow down" })
            val result = pool().publish(outerEvent(100))

            assertIs<RelayOutcome.RateLimited>(result.outcomes[a.url])
            assertEquals(3, a.eventMessagesReceived)
            assertEquals(setOf(b.url), result.acceptedBy)
        }

    @Test
    fun `a relay that asks for authentication gets a signed challenge response and then accepts`() =
        runTest {
            a.authChallenge = "challenge-123"
            val result = pool().publish(outerEvent(100))

            assertEquals(2, result.acceptedCount)
            val auth = a.receivedAuthEvents.single()
            assertEquals(22242, auth.kind)
            assertEquals(listOf(a.url), auth.tagValues("relay"))
            assertEquals(listOf("challenge-123"), auth.tagValues("challenge"))
            assertTrue(auth.verify())
        }

    @Test
    fun `subscribing gives stored events first and then live ones`() =
        runTest {
            val stored = outerEvent(100, "h1")
            a.inject(stored)
            val received = mutableListOf<NostrEvent>()
            backgroundScope.launch { pool().subscribe(listOf(hFilter("h1"))).collect { received.add(it) } }
            delay(1.seconds)
            val live = outerEvent(200, "h1")
            a.inject(live)
            delay(1.seconds)

            assertEquals(listOf(stored, live), received)
        }

    @Test
    fun `an event that two relays both deliver reaches the subscriber once`() =
        runTest {
            val received = mutableListOf<NostrEvent>()
            backgroundScope.launch { pool().subscribe(listOf(hFilter("h1"))).collect { received.add(it) } }
            delay(1.seconds)
            val event = outerEvent(100, "h1")
            a.inject(event)
            b.inject(event)
            delay(1.seconds)

            assertEquals(listOf(event), received)
        }

    @Test
    fun `a live subscription only receives events matching its filter`() =
        runTest {
            val received = mutableListOf<NostrEvent>()
            backgroundScope.launch { pool().subscribe(listOf(hFilter("h1"))).collect { received.add(it) } }
            delay(1.seconds)
            a.inject(outerEvent(100, "other"))
            val wanted = outerEvent(101, "h1")
            a.inject(wanted)
            delay(1.seconds)

            assertEquals(listOf(wanted), received)
        }

    @Test
    fun `events with a bad signature from a relay are dropped`() =
        runTest {
            val received = mutableListOf<NostrEvent>()
            backgroundScope.launch { pool().subscribe(listOf(hFilter("h1"))).collect { received.add(it) } }
            delay(1.seconds)
            val forged = outerEvent(100, "h1").let { it.copy(content = "changed after signing") }
            a.inject(forged)
            val good = outerEvent(101, "h1")
            a.inject(good)
            delay(1.seconds)

            assertEquals(listOf(good), received)
        }

    @Test
    fun `a subscription is restored after the connection drops`() =
        runTest {
            val received = mutableListOf<NostrEvent>()
            val pool = pool()
            backgroundScope.launch { pool.subscribe(listOf(hFilter("h1"))).collect { received.add(it) } }
            delay(1.seconds)

            a.dropConnections()
            b.dropConnections()
            delay(1.seconds)
            // Past the first 1 s reconnect delay both relays are connected again.
            delay(3.seconds)
            val after = outerEvent(300, "h1")
            a.inject(after)
            delay(1.seconds)

            assertEquals(ConnectionState.Connected, pool.connection(a.url)?.state?.value)
            assertEquals(listOf(after), received)
            assertEquals(2, a.connectionsOpened)
        }

    @Test
    fun `a relay that was down at the start is picked up when it comes back`() =
        runTest {
            a.online = false
            val received = mutableListOf<NostrEvent>()
            backgroundScope.launch { pool().subscribe(listOf(hFilter("h1"))).collect { received.add(it) } }
            delay(5.seconds)
            val event = outerEvent(100, "h1")
            a.inject(event)
            a.online = true
            delay(30.seconds)

            assertEquals(listOf(event), received)
        }

    @Test
    fun `fetching walks back through pages and returns everything oldest first`() =
        runTest {
            val events = (1L..10L).map { outerEvent(it * 10, "h1") }
            events.forEach { a.inject(it) }

            val fetched = pool(testConfig(pageSize = 3), a).fetch(hFilter("h1"))

            assertEquals(events.map { it.id }, fetched.map { it.id })
        }

    @Test
    fun `events sharing a second at a page boundary are not lost`() =
        runTest {
            val events =
                (1L..5L).flatMap { second ->
                    listOf(outerEvent(second, "h1", "x"), outerEvent(second, "h1", "y"))
                }
            events.forEach { a.inject(it) }

            val fetched = pool(testConfig(pageSize = 3), a).fetch(hFilter("h1"))

            assertEquals(events.map { it.id }.toSet(), fetched.map { it.id }.toSet())
        }

    @Test
    fun `fetching merges and deduplicates what different relays hold`() =
        runTest {
            val shared = outerEvent(50, "h1")
            val onlyA = outerEvent(60, "h1")
            val onlyB = outerEvent(40, "h1")
            listOf(shared, onlyA).forEach { a.inject(it) }
            listOf(shared, onlyB).forEach { b.inject(it) }

            val fetched = pool().fetch(hFilter("h1"))

            assertEquals(listOf(onlyB, shared, onlyA).map { it.id }, fetched.map { it.id })
        }

    @Test
    fun `fetching respects since and until`() =
        runTest {
            (1L..10L).forEach { a.inject(outerEvent(it * 10, "h1")) }

            val fetched = pool(testConfig(pageSize = 2), a).fetch(hFilter("h1").copy(since = 30, until = 70))

            assertEquals(listOf(30L, 40L, 50L, 60L, 70L), fetched.map { it.createdAt })
        }

    @Test
    fun `fetching gives what the reachable relays have when one is down`() =
        runTest {
            a.online = false
            val event = outerEvent(100, "h1")
            b.inject(event)

            val fetched = pool(testConfig().copy(fetchTimeout = 5.seconds)).fetch(hFilter("h1"))

            assertEquals(listOf(event), fetched)
        }

    @Test
    fun `closing a subscription tells the relay`() =
        runTest {
            val pool = pool()
            val job = backgroundScope.launch { pool.subscribe(listOf(hFilter("h1"))).toList() }
            delay(1.seconds)
            job.cancel()
            delay(1.seconds)
            val event = outerEvent(100, "h1")
            a.inject(event)

            // Nothing is subscribed any more, so a new subscriber starts from the stored state only.
            val again = mutableListOf<NostrEvent>()
            backgroundScope.launch { pool.subscribe(listOf(hFilter("h1"))).collect { again.add(it) } }
            delay(1.seconds)
            assertEquals(listOf(event), again)
        }
}
