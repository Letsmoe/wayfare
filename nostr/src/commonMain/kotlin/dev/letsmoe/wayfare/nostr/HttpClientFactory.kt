package dev.letsmoe.wayfare.nostr

import io.ktor.client.HttpClient

/**
 * An [HttpClient] with websockets installed and the platform's engine (OkHttp on Android and the JVM).
 * Keeps idle connections alive with protocol pings, so a dead relay is noticed within about a minute.
 */
public expect fun createRelayHttpClient(): HttpClient
