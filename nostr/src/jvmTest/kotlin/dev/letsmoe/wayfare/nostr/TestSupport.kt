package dev.letsmoe.wayfare.nostr

import kotlin.time.Duration.Companion.seconds

/** Retry delays without jitter, so tests can reason about exact virtual time. */
fun testConfig(
    pageSize: Int = 100,
    verifyIncoming: Boolean = true,
) = RelayConfig(
    reconnectBackoff = Backoff(1.seconds, 8.seconds, jitter = 0.0),
    rateLimitBackoff = Backoff(2.seconds, 30.seconds, jitter = 0.0),
    publishTimeout = 30.seconds,
    pageSize = pageSize,
    verifyIncoming = verifyIncoming,
)

/** A valid signed outer-looking event with a chosen time and tag; the relay tests do not need the encryption. */
fun outerEvent(
    createdAt: Long,
    tag: String = "t",
    content: String = "payload",
): NostrEvent = NostrEvent.sign(KeyPair.generate(), createdAt, WAYFARE_KIND, listOf(listOf("h", tag)), content)

fun hFilter(vararg tags: String) = Filter(kinds = listOf(WAYFARE_KIND), tags = mapOf("h" to tags.toList()))
