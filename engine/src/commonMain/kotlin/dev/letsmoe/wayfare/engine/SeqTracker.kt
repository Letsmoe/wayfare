package dev.letsmoe.wayfare.engine

/**
 * Tracks which sequence numbers this device holds per author and scope, to notice missing events
 * ("I have Ana's 5 and 7, so 6 is missing") and to tell peers what this device has seen.
 */
public class SeqTracker {
    private val seen = mutableMapOf<Pair<String, Scope>, MutableSet<Long>>()

    /** Records an event; returns false if this author already had an event with that seq. */
    public fun record(event: LogEvent): Boolean = seen.getOrPut(event.author to event.scope) { mutableSetOf() }.add(event.seq)

    /** The highest seq up to which this device holds every event of [author] in [scope]. */
    public fun contiguous(
        author: String,
        scope: Scope,
    ): Long {
        val seqs = seen[author to scope] ?: return 0
        var n = 0L
        while ((n + 1) in seqs) n++
        return n
    }

    /** Sequence numbers known to exist (below a held one) but not held, per author and scope. */
    public fun gaps(): Map<Pair<String, Scope>, List<Long>> =
        seen
            .mapValues { (_, seqs) ->
                val highest = seqs.maxOrNull() ?: 0
                (1..highest).filter { it !in seqs }
            }.filterValues { it.isNotEmpty() }

    /** Per author and scope, how far this device's log is complete; peers compare these. */
    public fun seenVector(): Map<Pair<String, Scope>, Long> = seen.keys.associateWith { (author, scope) -> contiguous(author, scope) }
}
