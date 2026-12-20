package dev.letsmoe.wayfare.ui.screens.settings

/** The relays a new install starts with (ARCHITECTURE.md, section 4). */
val DefaultRelays: List<String> =
    listOf(
        "wss://relay.damus.io",
        "wss://nos.lol",
        "wss://relay.primal.net",
        "wss://offchain.pub",
        "wss://relay.ditto.pub",
        "wss://relay.nostr.net",
    )
// TODO(session): the defaults belong to :session, which uses them for first start; the UI should read them from there.

/** Rules for the list of relays that the settings page edits. Plain functions, so they are easy to test. */
object RelayList {
    /** Games need this many relays to confirm an event (ARCHITECTURE.md, section 4). */
    const val RECOMMENDED_MINIMUM = 2

    /**
     * The relay address in the form the app stores: trimmed, with `wss://` added when the player left
     * the scheme out, and no trailing slash. Null if the text cannot be a relay address.
     */
    fun normalize(input: String): String? {
        val text = input.trim().trimEnd('/')
        if (text.isEmpty() || text.any { it.isWhitespace() }) return null
        val withScheme = if ("://" in text) text else "wss://$text"
        val host = withScheme.substringAfter("://")
        val validScheme = withScheme.startsWith("wss://") || withScheme.startsWith("ws://")
        val plausibleHost = host.contains('.') || host.startsWith("localhost")
        return withScheme.takeIf { validScheme && plausibleHost }
    }

    /** [relays] with [input] added, or unchanged if it is not an address or is already there. */
    fun add(
        relays: List<String>,
        input: String,
    ): List<String> {
        val relay = normalize(input) ?: return relays
        return if (relay in relays) relays else relays + relay
    }

    fun remove(
        relays: List<String>,
        relay: String,
    ): List<String> = relays - relay

    /** Whether there are fewer relays than events need to be confirmed. */
    fun isBelowRecommended(relays: List<String>): Boolean = relays.size < RECOMMENDED_MINIMUM
}
