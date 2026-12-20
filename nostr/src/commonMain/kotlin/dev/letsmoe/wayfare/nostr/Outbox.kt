package dev.letsmoe.wayfare.nostr

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

private const val MILLIS_PER_SECOND = 1000L

/** Per-relay retry state. Each is touched by one coroutine at a time (see [Outbox.flush]). */
private class RelayState {
    var failures = 0
    var retryAtMillis = 0L
    val rejectedEvents = HashSet<String>()
}

/**
 * Publishes events reliably: an event is kept in the [OutboxStore] until at least [requiredAcks]
 * relays have stored it, and each relay is retried with exponential backoff while it has not.
 *
 * Retries are tracked per relay, not per event, so one dead relay costs one timeout per pass, not
 * one per queued event, and a `rate-limited:` relay is left alone for a while. Once an event
 * has enough acknowledgements it leaves the queue even if some relays never got it; the other
 * relays and peers' backfill cover for those.
 */
public class Outbox(
    private val store: OutboxStore,
    private val pool: RelayPool,
    private val requiredAcks: Int = 2,
    private val backoff: Backoff = Backoff(initial = 2.seconds, max = 5.minutes),
    private val maxAge: Duration = 3.days,
    private val nowMillis: () -> Long = { Clock.System.now().toEpochMilliseconds() },
) {
    private val relays = pool.urls.associateWith { RelayState() }
    private val passLock = Mutex()
    private val wake = Channel<Unit>(Channel.CONFLATED)
    private val forgetBackoff = MutableStateFlow(false)

    /** Queues [event] and starts publishing it if [start] has been called. */
    public suspend fun enqueue(event: NostrEvent) {
        store.add(event, nowMillis() / MILLIS_PER_SECOND)
        wake.trySend(Unit)
    }

    /** How many events are still waiting for enough acknowledgements. */
    public suspend fun pendingCount(): Int = store.pending().size

    /** Forgets all backoff and tries every relay again soon, e.g. because the network just came back. */
    public fun retryNow() {
        forgetBackoff.value = true
        wake.trySend(Unit)
    }

    /**
     * Runs the retry loop in [scope] until it is cancelled: publish what is due, then sleep until the
     * next relay is due again or something new is queued.
     */
    public fun start(scope: CoroutineScope): Job =
        scope.launch {
            while (true) {
                val sleepMillis = flush()
                if (sleepMillis == null) wake.receive() else withTimeoutOrNull(sleepMillis) { wake.receive() }
            }
        }

    /**
     * One pass over the queue: every relay that is due is offered the events it lacks. Returns how
     * long until a relay is due again, or null when nothing is waiting for a retry.
     */
    public suspend fun flush(): Long? =
        passLock.withLock {
            if (forgetBackoff.compareAndSet(expect = true, update = false)) {
                relays.values.forEach { it.retryAtMillis = 0 }
            }
            dropExpired()
            val queued = store.pending()
            coroutineScope {
                relays.forEach { (url, state) -> launch { offerTo(url, state, queued) } }
            }
            removeCompleted()
            nextRetryDelay()
        }

    private suspend fun offerTo(
        url: String,
        state: RelayState,
        queued: List<OutboxEntry>,
    ) {
        if (state.retryAtMillis > nowMillis()) return
        for (entry in queued) {
            if (url in entry.ackedRelays || entry.event.id in state.rejectedEvents) continue
            when (val outcome = pool.publishTo(url, entry.event)) {
                is RelayOutcome.Accepted -> {
                    store.markAcked(entry.event.id, url)
                    state.failures = 0
                }

                is RelayOutcome.Rejected -> {
                    state.rejectedEvents.add(entry.event.id)
                }

                is RelayOutcome.RateLimited, is RelayOutcome.Unavailable -> {
                    // The relay is not taking events right now; the rest of the queue would fail the same way.
                    state.retryAtMillis = nowMillis() + backoff.delayFor(state.failures++).inWholeMilliseconds
                    return
                }
            }
        }
    }

    private suspend fun dropExpired() {
        val cutoff = nowMillis() / MILLIS_PER_SECOND - maxAge.inWholeSeconds
        store.pending().filter { it.enqueuedAt < cutoff }.forEach { store.remove(it.event.id) }
    }

    private suspend fun removeCompleted() {
        val needed = minOf(requiredAcks, relays.size)
        store.pending().filter { it.ackedRelays.size >= needed }.forEach { store.remove(it.event.id) }
    }

    private suspend fun nextRetryDelay(): Long? {
        val waiting = store.pending()
        if (waiting.isEmpty()) return null
        val now = nowMillis()
        val due =
            relays
                .filter { (_, state) -> waiting.any { it.event.id !in state.rejectedEvents } }
                .filter { (url, _) -> waiting.any { url !in it.ackedRelays } }
                .map { (_, state) -> state.retryAtMillis }
        // A relay with no failure on record is already due, which means a pass just made progress or is about to.
        return due.minOrNull()?.let { (it - now).coerceAtLeast(MIN_SLEEP_MILLIS) }
    }

    private companion object {
        const val MIN_SLEEP_MILLIS = 100L
    }
}
