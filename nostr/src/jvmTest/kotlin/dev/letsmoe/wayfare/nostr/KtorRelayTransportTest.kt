package dev.letsmoe.wayfare.nostr

import io.ktor.server.application.install
import io.ktor.server.cio.CIO
import io.ktor.server.engine.embeddedServer
import io.ktor.server.routing.routing
import io.ktor.server.websocket.WebSockets
import io.ktor.server.websocket.webSocket
import io.ktor.websocket.Frame
import io.ktor.websocket.readText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.seconds

/**
 * Runs the pool over real websockets (Ktor client with the platform engine against a Ktor CIO server on
 * localhost) to check the transport itself; the behavior tests use the in-memory network instead.
 */
class KtorRelayTransportTest {
    @Test
    fun `publishing, fetching and subscribing work over real websockets`() =
        runBlocking {
            val relay = FakeRelay("ws://localhost")
            val server =
                embeddedServer(CIO, port = 0) {
                    install(WebSockets)
                    routing {
                        webSocket("/") {
                            val session = relay.open()
                            val forwarding = launch { for (text in session.out) send(Frame.Text(text)) }
                            try {
                                for (frame in incoming) {
                                    if (frame is Frame.Text) {
                                        relay.receive(
                                            session,
                                            frame.readText(),
                                        )
                                    }
                                }
                            } finally {
                                relay.close(session)
                                forwarding.cancel()
                            }
                        }
                    }
                }.start(wait = false)
            val client = createRelayHttpClient()
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            try {
                val port =
                    server.engine
                        .resolvedConnectors()
                        .first()
                        .port
                val url = "ws://localhost:$port/"
                val pool = RelayPool(listOf(url), KtorRelayTransport(client), scope)

                withTimeout(20.seconds) {
                    val live = scope.launch { pool.subscribe(listOf(hFilter("h1"))).first() }
                    val event = outerEvent(100, "h1")
                    val published = pool.publish(event)
                    assertEquals(setOf(url), published.acceptedBy)

                    live.join()
                    assertEquals(listOf(event), pool.fetch(hFilter("h1")))
                }
            } finally {
                scope.cancel()
                client.close()
                server.stop(0, 0)
            }
        }
}
