package dev.letsmoe.wayfare.engine

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class SeqTrackerTest {
    private fun event(
        author: String,
        seq: Long,
    ) = LogEvent(id = "$author-$seq", author = author, scope = Scope.Game, seq = seq, hlc = Hlc(seq, 0), type = "x")

    @Test
    fun `a missing sequence number below a held one is a gap`() {
        val tracker = SeqTracker()
        listOf(1L, 2L, 5L).forEach { tracker.record(event("ana", it)) }
        assertEquals<Map<Pair<String, Scope>, List<Long>>>(mapOf(("ana" to Scope.Game) to listOf(3L, 4L)), tracker.gaps())
        assertEquals(2, tracker.contiguous("ana", Scope.Game))
    }

    @Test
    fun `the same sequence number twice is reported`() {
        val tracker = SeqTracker()
        tracker.record(event("ana", 1))
        assertFalse(tracker.record(event("ana", 1)))
    }
}
