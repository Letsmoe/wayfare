package dev.letsmoe.wayfare.nostr

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

private const val RATE_LIMITED = "rate-limited:"
private const val DUPLICATE = "duplicate:"
private const val ERROR = "error:"

/** What a relay's `OK` means for a publisher. */
private sealed interface Verdict {
    data class Final(
        val outcome: RelayOutcome,
    ) : Verdict

    data class Throttled(
        val message: String,
    ) : Verdict

    data class NeedsAuth(
        val message: String,
    ) : Verdict
}

private fun interpret(ok: RelayMessage.Ok): Verdict =
    when {
        ok.accepted || ok.message.startsWith(DUPLICATE) -> Verdict.Final(RelayOutcome.Accepted(ok.message))
        ok.message.startsWith(RATE_LIMITED) -> Verdict.Throttled(ok.message)
        ok.message.startsWith(AUTH_REQUIRED) -> Verdict.NeedsAuth(ok.message)
        ok.message.startsWith(ERROR) -> Verdict.Final(RelayOutcome.Unavailable(ok.message))
        else -> Verdict.Final(RelayOutcome.Rejected(ok.message))
    }

/** How often one publish has already been retried, and for what. */
private class Retries {
    var rateLimited = 0
    var authenticated = false
}

/** Sends events over whatever socket the connection currently has and interprets the relay's answer. */
internal class RelayPublisher(
    private val socket: StateFlow<RelaySocket?>,
    private val pendingReplies: PendingReplies,
    private val auth: RelayAuth,
    private val config: RelayConfig,
) {
    suspend fun publish(event: NostrEvent): RelayOutcome =
        withTimeoutOrNull(config.publishTimeout) { publishUntilAnswered(event) }
            ?: RelayOutcome.Unavailable("timed out waiting for the relay")

    private suspend fun publishUntilAnswered(event: NostrEvent): RelayOutcome {
        val retries = Retries()
        var outcome: RelayOutcome? = null
        while (outcome == null) outcome = publishOnce(event, retries)
        return outcome
    }

    /** One attempt. Null means "try again": the connection dropped, or we waited out a throttle or an AUTH. */
    private suspend fun publishOnce(
        event: NostrEvent,
        retries: Retries,
    ): RelayOutcome? =
        when (val reply = sendAndAwaitReply(event)) {
            Reply.ConnectionLost -> {
                null
            }

            Reply.Silence -> {
                RelayOutcome.Unavailable("the relay did not answer")
            }

            is Reply.FromRelay -> {
                when (val verdict = interpret(reply.ok)) {
                    is Verdict.Final -> verdict.outcome
                    is Verdict.Throttled -> backOffOrGiveUp(verdict, retries)
                    is Verdict.NeedsAuth -> authenticateOrGiveUp(verdict, retries)
                }
            }
        }

    private suspend fun backOffOrGiveUp(
        verdict: Verdict.Throttled,
        retries: Retries,
    ): RelayOutcome? {
        if (retries.rateLimited >= config.maxRateLimitRetries) return RelayOutcome.RateLimited(verdict.message)
        delay(config.rateLimitBackoff.delayFor(retries.rateLimited++))
        return null
    }

    private suspend fun authenticateOrGiveUp(
        verdict: Verdict.NeedsAuth,
        retries: Retries,
    ): RelayOutcome? {
        if (retries.authenticated || !auth.await(config.authTimeout)) return RelayOutcome.Rejected(verdict.message)
        retries.authenticated = true
        return null
    }

    private suspend fun sendAndAwaitReply(event: NostrEvent): Reply {
        val open = socket.filterNotNull().first()
        val pending = pendingReplies.expect(event.id)
        val sent = catching { open.send(ClientMessage.event(event)) }
        val reply =
            if (sent.isSuccess) {
                withTimeoutOrNull(config.okTimeout) { pending.await() } ?: Reply.Silence
            } else {
                // The socket is dead but the connection loop has not noticed yet; give it a moment to reconnect.
                delay(config.reconnectBackoff.delayFor(0))
                Reply.ConnectionLost
            }
        pendingReplies.forget(event.id)
        return reply
    }
}
