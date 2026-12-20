package dev.letsmoe.wayfare.nostr

import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch

/**
 * How far before the cursor catch-up starts. Peers' clocks differ and an event can sit in someone's
 * outbox for a while, so the cursor (the newest event time seen) is not a clean boundary.
 */
public const val BACKFILL_OVERLAP_SECONDS: Long = 15 * 60

private const val MAX_TAGS_PER_FILTER = 50
private const val MILLIS_PER_SECOND = 1000L

/**
 * Builds the relay queries for one game: catching up on what happened while the app was away, and
 * following what happens now.
 *
 * Events carry the tag of the hour they were published in, so "everything since the cursor" is a
 * list of hourly tags. Relays do not like huge filters, so long gaps are split into several.
 */
public class Backfill(
    private val game: GameKeys,
) {
    /**
     * The filters that fetch every event published from [since] (epoch seconds, minus the overlap) up to
     * [now] and the hour after it (for peers whose clocks run ahead).
     */
    public fun catchUpFilters(
        since: Long,
        now: Long,
    ): List<Filter> {
        val from = (since - BACKFILL_OVERLAP_SECONDS).coerceAtLeast(0)
        val tags = (windowIndex(from)..windowIndex(now) + 1).map { windowTag(game, it) }
        return tags.chunked(MAX_TAGS_PER_FILTER).map { chunk ->
            Filter(kinds = listOf(WAYFARE_KIND), tags = mapOf("h" to chunk), since = from)
        }
    }

    /**
     * The filter for live events at [now]: the previous, current and next hour. The previous hour
     * covers events still arriving late; the next covers peers with fast clocks. Pass [since] to skip
     * stored events older than that.
     */
    public fun liveFilter(
        now: Long,
        since: Long? = null,
    ): Filter {
        val index = windowIndex(now)
        val tags = (index - 1..index + 1).map { windowTag(game, it) }
        return Filter(kinds = listOf(WAYFARE_KIND), tags = mapOf("h" to tags), since = since)
    }

    /** Fetches everything [catchUpFilters] describes from [pool], merged and deduplicated, oldest first. */
    public suspend fun catchUp(
        pool: RelayPool,
        since: Long,
        now: Long,
    ): List<NostrEvent> =
        catchUpFilters(since, now)
            .flatMap { pool.fetch(it) }
            .distinctBy { it.id }
            .sortedWith(compareBy({ it.createdAt }, { it.id }))

    /**
     * A live subscription that moves itself to the right tags when the hour changes. The new
     * subscription is opened before the old one is closed, so no event falls between them, and events
     * seen by both are delivered once. [nowSeconds] is the clock; replace it in tests.
     */
    public fun live(
        pool: RelayPool,
        since: Long? = null,
        nowSeconds: () -> Long,
    ): Flow<NostrEvent> =
        channelFlow {
            val seen = SeenIds()
            var current: Job? = null
            while (true) {
                val now = nowSeconds()
                val next =
                    launch { pool.subscribe(listOf(liveFilter(now, since))).collect { if (seen.add(it.id)) send(it) } }
                current?.cancel()
                current = next
                val secondsLeft = (windowIndex(now) + 1) * WINDOW_SECONDS - now
                delay(secondsLeft * MILLIS_PER_SECOND)
            }
        }
}
