package dev.letsmoe.wayfare.nostr

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** An outer event waiting to reach enough relays, and the relays that already have it. */
public data class OutboxEntry(
    val event: NostrEvent,
    /** When the event was queued, in epoch seconds; entries older than the outbox's maximum age are dropped. */
    val enqueuedAt: Long,
    val ackedRelays: Set<String>,
)

/**
 * Where the outbox keeps events that have not reached enough relays yet. The app implements this
 * on its database so the queue survives a process death; [InMemoryOutboxStore] is for tests and
 * for callers that do not need persistence.
 *
 * Implementations must be safe to call from several coroutines at once, and every function must
 * tolerate an unknown event id (the entry may have just been removed).
 */
public interface OutboxStore {
    /** Queues [event]. Adding an event that is already queued changes nothing. */
    public suspend fun add(
        event: NostrEvent,
        enqueuedAt: Long,
    )

    /** Every queued entry, oldest first. */
    public suspend fun pending(): List<OutboxEntry>

    /** Records that [relayUrl] stored the event. */
    public suspend fun markAcked(
        eventId: String,
        relayUrl: String,
    )

    /** Forgets the entry. */
    public suspend fun remove(eventId: String)
}

/** An [OutboxStore] that lives only as long as the process. */
public class InMemoryOutboxStore : OutboxStore {
    private val lock = Mutex()
    private val entries = LinkedHashMap<String, OutboxEntry>()

    override suspend fun add(
        event: NostrEvent,
        enqueuedAt: Long,
    ) {
        lock.withLock { entries.getOrPut(event.id) { OutboxEntry(event, enqueuedAt, emptySet()) } }
    }

    override suspend fun pending(): List<OutboxEntry> = lock.withLock { entries.values.toList() }

    override suspend fun markAcked(
        eventId: String,
        relayUrl: String,
    ) {
        lock.withLock { entries[eventId]?.let { entries[eventId] = it.copy(ackedRelays = it.ackedRelays + relayUrl) } }
    }

    override suspend fun remove(eventId: String) {
        lock.withLock { entries.remove(eventId) }
    }
}
