package dev.letsmoe.wayfare.nostr

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

@OptIn(ExperimentalCoroutinesApi::class)
class BackfillTest {
    private val game = GameKeys.fromSecret(ByteArray(32) { 42 })
    private val backfill = Backfill(game)
    private val hour = 3600L
    private val start = 500 * hour + 20 * 60 // 20 minutes into hour 500

    private fun eventIn(
        index: Long,
        offset: Long = 10,
    ) = outerEvent(index * hour + offset, windowTag(game, index))

    @Test
    fun `catching up asks for every hour from fifteen minutes before the cursor to the next hour`() {
        val since = 500 * hour + 5 * 60
        val now = 503 * hour + 10 * 60

        val filter = backfill.catchUpFilters(since, now).single()

        assertEquals(listOf(WAYFARE_KIND), filter.kinds)
        assertEquals(since - 15 * 60, filter.since)
        // The cursor is 5 minutes into hour 500, so the overlap reaches back into hour 499; the end is now + 1 hour.
        assertEquals((499L..504L).map { windowTag(game, it) }, filter.tags["h"])
    }

    @Test
    fun `a long absence is split into several filters of limited size`() {
        val filters = backfill.catchUpFilters(since = 0, now = 200 * hour)

        assertTrue(filters.size > 1)
        assertTrue(filters.all { it.tags.getValue("h").size <= 50 })
        assertEquals(202, filters.sumOf { it.tags.getValue("h").size }, "hours 0 to 201")
    }

    @Test
    fun `the live filter covers the previous, current and next hour`() {
        val filter = backfill.liveFilter(start)
        assertEquals(listOf(499L, 500L, 501L).map { windowTag(game, it) }, filter.tags["h"])
        assertEquals(listOf(WAYFARE_KIND), filter.kinds)
    }

    @Test
    fun `catching up returns events from the missed hours and nothing from other games or older hours`() =
        runTest {
            val relay = FakeRelay("wss://a.example")
            val missed = listOf(eventIn(501), eventIn(502, 50), eventIn(503))
            val tooOld = eventIn(490)
            val otherGame = outerEvent(502 * hour, windowTag(GameKeys.fromSecret(ByteArray(32) { 1 }), 502))
            (missed + tooOld + otherGame).forEach { relay.inject(it) }
            val pool = RelayPool(listOf(relay.url), FakeNetwork(relay), backgroundScope, testConfig(pageSize = 2))

            val caught = backfill.catchUp(pool, since = 501 * hour, now = 503 * hour + 5)

            assertEquals(missed.map { it.id }, caught.map { it.id })
        }

    @Test
    fun `the live subscription follows the clock into the next hour`() =
        runTest {
            val relay = FakeRelay("wss://a.example")
            val pool = RelayPool(listOf(relay.url), FakeNetwork(relay), backgroundScope, testConfig())
            val nowSeconds = { start + currentTime / 1000 }
            val received = mutableListOf<NostrEvent>()
            backgroundScope.launch { backfill.live(pool, nowSeconds = nowSeconds).collect { received.add(it) } }
            delay(5.seconds)

            val thisHour = eventIn(500)
            val nextHour = eventIn(501)
            val farFuture = eventIn(503)
            listOf(thisHour, nextHour, farFuture).forEach { relay.inject(it) }
            delay(5.seconds)
            assertEquals(listOf(thisHour, nextHour), received, "hour 503 is outside the live window")

            delay(1.hours) // the clock is now in hour 501, so the window is 500 to 502
            val later = eventIn(502, 20)
            relay.inject(later)
            val stillOutside = eventIn(504)
            relay.inject(stillOutside)
            delay(5.seconds)

            assertEquals(listOf(thisHour, nextHour, later), received)
        }

    @Test
    fun `rolling the live subscription does not deliver events twice`() =
        runTest {
            val relay = FakeRelay("wss://a.example")
            val pool = RelayPool(listOf(relay.url), FakeNetwork(relay), backgroundScope, testConfig())
            val nowSeconds = { start + currentTime / 1000 }
            val received = mutableListOf<NostrEvent>()
            backgroundScope.launch { backfill.live(pool, nowSeconds = nowSeconds).collect { received.add(it) } }
            delay(5.seconds)
            val event = eventIn(500)
            relay.inject(event)

            delay(1.hours + 10.minutes) // hour 500's tag is still inside the new window, so the relay resends it

            assertEquals(listOf(event), received)
        }
}
