package dev.letsmoe.wayfare.nostr

import kotlinx.coroutines.flow.Flow

/**
 * One open websocket to a relay, reduced to text frames. This is the seam tests use to run the
 * relay code against an in-memory relay; production uses [KtorRelayTransport].
 */
public interface RelaySocket {
    /**
     * Text frames from the relay, in order. The flow ends when the connection closes and may throw if
     * it breaks; either way the connection is gone.
     */
    public val incoming: Flow<String>

    /** Sends one text frame; throws if the connection is closed. */
    public suspend fun send(text: String)

    /** Closes the connection. Safe to call on an already-closed socket. */
    public suspend fun close()
}

/** Opens websockets to relays. */
public interface RelayTransport {
    /** Connects to [url] (`wss://...`); throws if the relay cannot be reached. */
    public suspend fun connect(url: String): RelaySocket
}
