package dev.letsmoe.wayfare.nostr

import io.ktor.client.HttpClient
import io.ktor.client.plugins.websocket.DefaultClientWebSocketSession
import io.ktor.client.plugins.websocket.webSocketSession
import io.ktor.websocket.Frame
import io.ktor.websocket.close
import io.ktor.websocket.readText
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.receiveAsFlow

/**
 * Relay websockets over Ktor. [client] must have the `WebSockets` plugin installed; [createRelayHttpClient]
 * builds one with the platform's engine.
 */
public class KtorRelayTransport(
    private val client: HttpClient,
) : RelayTransport {
    override suspend fun connect(url: String): RelaySocket = KtorRelaySocket(client.webSocketSession(url))
}

private class KtorRelaySocket(
    private val session: DefaultClientWebSocketSession,
) : RelaySocket {
    override val incoming: Flow<String> =
        session.incoming.receiveAsFlow().mapNotNull { frame -> (frame as? Frame.Text)?.readText() }

    override suspend fun send(text: String) = session.send(Frame.Text(text))

    override suspend fun close() {
        runCatching { session.close() }
    }
}
