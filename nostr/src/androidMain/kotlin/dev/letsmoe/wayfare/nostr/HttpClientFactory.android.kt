package dev.letsmoe.wayfare.nostr

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.websocket.WebSockets
import java.util.concurrent.TimeUnit

private const val PING_SECONDS = 30L

public actual fun createRelayHttpClient(): HttpClient =
    HttpClient(OkHttp) {
        // OkHttp ignores Ktor's own ping setting, so the interval is set on the OkHttp client.
        engine { config { pingInterval(PING_SECONDS, TimeUnit.SECONDS) } }
        install(WebSockets)
    }
