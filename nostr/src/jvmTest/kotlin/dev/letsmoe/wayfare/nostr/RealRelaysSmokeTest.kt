package dev.letsmoe.wayfare.nostr

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Duration.Companion.seconds

/**
 * Publishes one sealed event to public relays and reads it back. Off by default so the normal test
 * run never touches the network; run it with
 * `./gradlew :nostr:jvmTest -Dwayfare.realRelays=true --tests '*RealRelaysSmokeTest*'`.
 */
class RealRelaysSmokeTest {
    private val relays = listOf("wss://nos.lol", "wss://relay.damus.io")

    @Test
    fun `a sealed event published to public relays can be fetched back and opened`() {
        if (System.getProperty("wayfare.realRelays") != "true") return
        runBlocking {
            val client = createRelayHttpClient()
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            try {
                val pool = RelayPool(relays, KtorRelayTransport(client), scope)
                val game = GameKeys.fromSecret(randomBytes(32))
                val now = Clock.System.now().epochSeconds
                val inner = NostrEvent.sign(KeyPair.generate(), now, kind = 1, content = "wayfare smoke test")
                val sealed = Envelope.seal(inner, game, now = now)

                withTimeout(60.seconds) {
                    val result = pool.publish(sealed)
                    println("publish results: ${result.outcomes}")
                    assertTrue(result.acceptedCount >= 1, "no relay accepted the event: ${result.outcomes}")

                    val fetched = pool.fetch(Backfill(game).catchUpFilters(since = now - 60, now = now).single())
                    println("fetched ${fetched.size} event(s)")
                    assertEquals(inner, fetched.firstNotNullOf { Envelope.open(it, game) }.event)
                }
            } finally {
                scope.cancel()
                client.close()
            }
        }
    }
}
