package dev.letsmoe.wayfare.engine

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class HybridClockTest {
    @Test
    fun `stamps follow the wall clock when it moves forward`() {
        var now = 1_000L
        val clock = HybridClock { now }
        assertEquals(Hlc(1_000, 0), clock.next())
        now = 2_000
        assertEquals(Hlc(2_000, 0), clock.next())
    }

    @Test
    fun `stamps keep increasing when the wall clock stalls or jumps back`() {
        var now = 5_000L
        val clock = HybridClock { now }
        val first = clock.next()
        val second = clock.next()
        now = 4_000
        val third = clock.next()
        assertTrue(first < second && second < third)
        assertEquals(5_000, third.millis)
    }

    @Test
    fun `a new stamp comes after every stamp seen from other devices`() {
        val clock = HybridClock { 1_000L }
        val remote = Hlc(9_000, 3)
        clock.observe(remote)
        assertTrue(clock.next() > remote)
    }
}
