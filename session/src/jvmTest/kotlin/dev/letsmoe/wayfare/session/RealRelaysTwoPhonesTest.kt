package dev.letsmoe.wayfare.session

import dev.letsmoe.wayfare.nostr.KtorRelayTransport
import dev.letsmoe.wayfare.nostr.RelayTransport
import dev.letsmoe.wayfare.nostr.createRelayHttpClient

/**
 * The same two-phone game over real public relays. It publishes a few dozen encrypted events that
 * expire after 30 days, so it only runs when asked:
 *
 *     ./gradlew :session:jvmTest -Dwayfare.realRelays=true --tests '*RealRelays*'
 */
class RealRelaysTwoPhonesTest : TwoPhonesTest() {
    override val transport: RelayTransport by lazy { KtorRelayTransport(createRelayHttpClient()) }
    override val relays: List<String> = listOf("wss://nos.lol", "wss://relay.damus.io", "wss://relay.primal.net")

    override fun enabled(): Boolean = System.getProperty("wayfare.realRelays") == "true"
}
