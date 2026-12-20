package dev.letsmoe.wayfare.nostr

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration

// The bookkeeping a RelayConnection needs, split out so the connection itself reads as
// "connect, reconnect, route messages".

internal const val AUTH_REQUIRED = "auth-required:"
private const val AUTH_KIND = 22242

internal class Subscription(
    val id: String,
    val filters: List<Filter>,
    val frames: Channel<RelayFrame>,
    var awaitingAuth: Boolean = false,
)

/** The live subscriptions of one connection, by id. */
internal class SubscriptionRegistry {
    private val lock = Mutex()
    private val subscriptions = mutableMapOf<String, Subscription>()

    suspend fun add(subscription: Subscription) = lock.withLock { subscriptions[subscription.id] = subscription }

    suspend fun remove(id: String) = lock.withLock { subscriptions.remove(id) }

    suspend fun all(): List<Subscription> = lock.withLock { subscriptions.values.toList() }

    suspend fun deliver(
        id: String,
        frame: RelayFrame,
    ) {
        lock.withLock { subscriptions[id]?.frames?.trySend(frame) }
    }

    /**
     * Handles a relay ending a subscription. One that ended for `auth-required:` is kept, to be sent
     * again once we have authenticated; any other ending is reported to the collector and final.
     */
    suspend fun onClosed(
        closed: RelayMessage.Closed,
        authenticated: Boolean,
    ) {
        lock.withLock {
            val subscription = subscriptions[closed.subscriptionId] ?: return
            if (closed.message.startsWith(AUTH_REQUIRED) && !authenticated) {
                subscription.awaitingAuth = true
            } else {
                subscriptions.remove(subscription.id)
                subscription.frames.trySend(RelayFrame.Closed(closed.message))
                subscription.frames.close()
            }
        }
    }

    suspend fun takeAwaitingAuth(): List<Subscription> =
        lock.withLock { subscriptions.values.filter { it.awaitingAuth }.onEach { it.awaitingAuth = false } }

    suspend fun closeAll() {
        lock.withLock {
            subscriptions.values.forEach { it.frames.close() }
            subscriptions.clear()
        }
    }
}

/** How a relay answered an EVENT, or why it did not. */
internal sealed interface Reply {
    data class FromRelay(
        val ok: RelayMessage.Ok,
    ) : Reply

    data object ConnectionLost : Reply

    data object Silence : Reply
}

/** Events sent and waiting for their `OK`, by event id. */
internal class PendingReplies {
    private val lock = Mutex()
    private val pending = mutableMapOf<String, CompletableDeferred<Reply>>()

    suspend fun expect(eventId: String): CompletableDeferred<Reply> =
        lock.withLock { pending.getOrPut(eventId) { CompletableDeferred() } }

    suspend fun complete(
        eventId: String,
        reply: Reply,
    ) {
        lock.withLock { pending[eventId]?.complete(reply) }
    }

    suspend fun forget(eventId: String) {
        lock.withLock { pending.remove(eventId) }
    }

    suspend fun failAll() {
        lock.withLock {
            pending.values.forEach { it.complete(Reply.ConnectionLost) }
            pending.clear()
        }
    }
}

/**
 * NIP-42 for one connection: answers a challenge by signing with a throwaway key (a relay that
 * wants authentication wants a pubkey it can rate-limit, not an identity) and tracks the result.
 */
internal class RelayAuth(
    private val relayUrl: String,
    private val clock: () -> Long,
) {
    private val key by lazy { KeyPair.generate() }
    private var challengeEventId: String? = null
    private val authenticated = MutableStateFlow(false)

    val isAuthenticated: StateFlow<Boolean> get() = authenticated

    /** Forgets everything; each websocket authenticates on its own. */
    fun reset() {
        challengeEventId = null
        authenticated.value = false
    }

    /** The signed response to [challenge], ready to send. */
    fun respondTo(challenge: String): NostrEvent {
        val tags = listOf(listOf("relay", relayUrl), listOf("challenge", challenge))
        return NostrEvent.sign(key, clock(), AUTH_KIND, tags).also { challengeEventId = it.id }
    }

    /** True if [eventId] is our response to a challenge. */
    fun isResponse(eventId: String): Boolean = eventId == challengeEventId

    fun markAuthenticated() {
        authenticated.value = true
    }

    /** Waits up to [timeout] for the relay to accept our response. */
    suspend fun await(timeout: Duration): Boolean =
        authenticated.value || withTimeoutOrNull(timeout) { authenticated.first { it } } == true
}
