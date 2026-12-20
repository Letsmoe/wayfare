package dev.letsmoe.wayfare.nostr

import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/** Whether a [RelayConnection] currently has a working websocket. */
public enum class ConnectionState { Disconnected, Connecting, Connected }

/** What a relay sent on one subscription. */
public sealed interface RelayFrame {
    /** A stored or live event. */
    public data class Event(
        val event: NostrEvent,
    ) : RelayFrame

    /** The relay has sent everything it had stored; later events are live. */
    public data object EndOfStoredEvents : RelayFrame

    /** The relay ended the subscription for [reason]; no more frames follow. */
    public data class Closed(
        val reason: String,
    ) : RelayFrame
}

/** What happened when one relay was asked to store an event. */
public sealed interface RelayOutcome {
    /** The relay has the event (an `OK true`, or a `duplicate:` reply, which means the same). */
    public data class Accepted(
        val message: String,
    ) : RelayOutcome

    /** The relay will never take this event: `blocked:`, `invalid:`, `pow:`, `restricted:` and the like. */
    public data class Rejected(
        val message: String,
    ) : RelayOutcome

    /** The relay is throttling us (`rate-limited:`) and still was after backing off. Try again later. */
    public data class RateLimited(
        val message: String,
    ) : RelayOutcome

    /** No answer: not connected, no reply in time, or a transient relay `error:`. Try again later. */
    public data class Unavailable(
        val reason: String,
    ) : RelayOutcome
}

/** True for [RelayOutcome.Accepted]. */
public val RelayOutcome.isAccepted: Boolean get() = this is RelayOutcome.Accepted

/** The outcome of publishing one event to every relay of a pool, by relay URL. */
public data class PublishResult(
    val outcomes: Map<String, RelayOutcome>,
) {
    /** The relays that have the event. */
    public val acceptedBy: Set<String> get() = outcomes.filterValues { it.isAccepted }.keys

    /** How many relays have the event. */
    public val acceptedCount: Int get() = acceptedBy.size
}

/** Timeouts and limits for relay connections. The defaults suit mobile networks. */
public data class RelayConfig(
    /** Delays between reconnect attempts. */
    val reconnectBackoff: Backoff = Backoff(),
    /** Delays when a relay answers `rate-limited:`. */
    val rateLimitBackoff: Backoff = Backoff(initial = 2.seconds, max = 30.seconds),
    /** How long [RelayConnection.publish] keeps trying (connecting, backing off) before giving up. */
    val publishTimeout: Duration = 30.seconds,
    /** How long to wait for a relay's `OK` after sending an event. */
    val okTimeout: Duration = 10.seconds,
    /** How long to wait for a relay to authenticate us (NIP-42) before giving up on a publish. */
    val authTimeout: Duration = 5.seconds,
    /** How long one fetch page may take, connecting included. */
    val fetchTimeout: Duration = 30.seconds,
    /** A connection that stays up this long is considered healthy and resets the reconnect backoff. */
    val stableAfter: Duration = 30.seconds,
    /** How many times a `rate-limited:` reply is waited out and retried before reporting it. */
    val maxRateLimitRetries: Int = 2,
    /** Events requested per page when fetching; a page this full means there may be more. */
    val pageSize: Int = 100,
    /** Drop events from relays whose id or signature is wrong. */
    val verifyIncoming: Boolean = true,
    /** The current time in epoch seconds; replaceable in tests. */
    val clock: () -> Long = { Clock.System.now().epochSeconds },
)
