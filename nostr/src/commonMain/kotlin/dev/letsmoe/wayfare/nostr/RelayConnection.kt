package dev.letsmoe.wayfare.nostr

import com.vitorpamplona.crypto.random.RandomInstance
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val SUBSCRIPTION_ID_LENGTH = 12
private const val NOTICE_BUFFER = 16

/**
 * One relay: a websocket kept open for as long as the connection lives, reconnecting with
 * exponential backoff, with its subscriptions restored after every reconnect.
 *
 * It starts connecting as soon as it is created and runs in [scope] until [close] is called or the
 * scope ends. All functions are safe to call from any coroutine.
 */
public class RelayConnection(
    /** The relay's websocket URL. */
    public val url: String,
    private val transport: RelayTransport,
    scope: CoroutineScope,
    private val config: RelayConfig = RelayConfig(),
) {
    private val socket = MutableStateFlow<RelaySocket?>(null)
    private val connectionState = MutableStateFlow(ConnectionState.Disconnected)
    private val noticeFlow =
        MutableSharedFlow<String>(extraBufferCapacity = NOTICE_BUFFER, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    private val subscriptions = SubscriptionRegistry()
    private val pendingReplies = PendingReplies()
    private val auth = RelayAuth(url, config.clock)
    private val publisher = RelayPublisher(socket, pendingReplies, auth, config)
    private val loop: Job

    /** Human-readable `NOTICE` messages from the relay, for diagnostics. Not replayed to late collectors. */
    public val notices: SharedFlow<String> get() = noticeFlow

    /** Whether a websocket is open right now. */
    public val state: StateFlow<ConnectionState> get() = connectionState

    init {
        loop = scope.launch { connectionLoop() }
    }

    /** Stops reconnecting, closes the websocket and ends every subscription. */
    public fun close() {
        loop.cancel()
    }

    /**
     * Subscribes with [filters]. The relay's stored events arrive first, then [RelayFrame.EndOfStoredEvents],
     * then live events. The subscription is registered when collection starts, survives reconnects
     * (the filters are sent again, so stored events can repeat), and is closed on the relay when the
     * collector stops.
     */
    public fun subscribe(filters: List<Filter>): Flow<RelayFrame> =
        flow {
            val subscription =
                Subscription(RandomInstance.randomChars(SUBSCRIPTION_ID_LENGTH), filters, Channel(Channel.UNLIMITED))
            subscriptions.add(subscription)
            try {
                sendIfConnected(ClientMessage.request(subscription.id, filters))
                for (frame in subscription.frames) emit(frame)
            } finally {
                withContext(NonCancellable) {
                    subscriptions.remove(subscription.id)
                    sendIfConnected(ClientMessage.close(subscription.id))
                }
            }
        }

    /**
     * Asks the relay to store [event] and reports what it answered. Waits for a connection, retries after a
     * dropped connection, and waits out `rate-limited:` replies, all within [RelayConfig.publishTimeout].
     */
    public suspend fun publish(event: NostrEvent): RelayOutcome = publisher.publish(event)

    private suspend fun sendIfConnected(text: String) {
        socket.value?.let { catching { it.send(text) } }
    }

    private suspend fun connectionLoop() {
        var attempt = 0
        try {
            while (true) {
                connectionState.value = ConnectionState.Connecting
                val opened = catching { transport.connect(url) }.getOrNull()
                if (opened != null) {
                    coroutineScope {
                        val healthy =
                            launch {
                                delay(config.stableAfter)
                                attempt = 0
                            }
                        runSession(opened)
                        healthy.cancel()
                    }
                }
                connectionState.value = ConnectionState.Disconnected
                delay(config.reconnectBackoff.delayFor(attempt++))
            }
        } finally {
            withContext(NonCancellable) { shutDown() }
        }
    }

    private suspend fun shutDown() {
        connectionState.value = ConnectionState.Disconnected
        subscriptions.closeAll()
    }

    private suspend fun runSession(opened: RelaySocket) {
        auth.reset()
        socket.value = opened
        connectionState.value = ConnectionState.Connected
        try {
            // The socket is published before the list is read, so a subscription added in between is
            // sent twice (harmless: same id) rather than never.
            subscriptions.all().forEach { catching { opened.send(ClientMessage.request(it.id, it.filters)) } }
            catching { opened.incoming.collect { text -> RelayMessage.parse(text)?.let { handle(opened, it) } } }
        } finally {
            withContext(NonCancellable) {
                socket.value = null
                pendingReplies.failAll()
                opened.close()
            }
        }
    }

    private suspend fun handle(
        opened: RelaySocket,
        message: RelayMessage,
    ) {
        when (message) {
            is RelayMessage.Event -> {
                subscriptions.deliver(message.subscriptionId, RelayFrame.Event(message.event))
            }

            is RelayMessage.EndOfStoredEvents -> {
                subscriptions.deliver(
                    message.subscriptionId,
                    RelayFrame.EndOfStoredEvents,
                )
            }

            is RelayMessage.Ok -> {
                handleOk(opened, message)
            }

            is RelayMessage.Closed -> {
                subscriptions.onClosed(message, auth.isAuthenticated.value)
            }

            is RelayMessage.Auth -> {
                catching { opened.send(ClientMessage.auth(auth.respondTo(message.challenge))) }
            }

            is RelayMessage.Notice -> {
                noticeFlow.tryEmit(message.message)
            }
        }
    }

    private suspend fun handleOk(
        opened: RelaySocket,
        ok: RelayMessage.Ok,
    ) {
        when {
            !auth.isResponse(ok.eventId) -> {
                pendingReplies.complete(ok.eventId, Reply.FromRelay(ok))
            }

            ok.accepted -> {
                auth.markAuthenticated()
                subscriptions.takeAwaitingAuth().forEach {
                    catching {
                        opened.send(
                            ClientMessage.request(it.id, it.filters),
                        )
                    }
                }
            }
        }
    }
}
