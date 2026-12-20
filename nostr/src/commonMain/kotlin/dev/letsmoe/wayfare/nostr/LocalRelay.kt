package dev.letsmoe.wayfare.nostr

import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * A relay that lives in memory, speaking NIP-01 through the same [RelayTransport] seam as real
 * relays. Every URL connects to the same store. Used by session tests, and by the app for practice
 * games on one phone without any network.
 */
public class LocalRelay : RelayTransport {
    private val lock = Mutex()
    private val stored = LinkedHashMap<String, NostrEvent>()
    private val sockets = mutableListOf<Socket>()

    /** Every event this relay holds. */
    public suspend fun events(): List<NostrEvent> = lock.withLock { stored.values.toList() }

    override suspend fun connect(url: String): RelaySocket = Socket().also { lock.withLock { sockets += it } }

    private inner class Socket : RelaySocket {
        private val toClient = Channel<String>(Channel.UNLIMITED)
        private val subscriptions = mutableMapOf<String, List<Filter>>()

        override val incoming: Flow<String> = toClient.receiveAsFlow()

        override suspend fun send(text: String) {
            val message =
                runCatching {
                    kotlinx.serialization.json.Json
                        .parseToJsonElement(text)
                        .jsonArray
                }.getOrNull() ?: return
            when (message.getOrNull(0)?.jsonPrimitive?.content) {
                "EVENT" -> publish(NostrEvent.fromJson(message[1].toString()))
                "REQ" -> request(message)
                "CLOSE" -> lock.withLock { subscriptions.remove(message[1].jsonPrimitive.content) }
            }
        }

        override suspend fun close() {
            toClient.close()
            lock.withLock { sockets -= this }
        }

        private suspend fun publish(event: NostrEvent) {
            val fresh = lock.withLock { stored.put(event.id, event) == null }
            reply(JsonArray(listOf(JsonPrimitive("OK"), JsonPrimitive(event.id), JsonPrimitive(true), JsonPrimitive(""))))
            if (!fresh) return
            val listeners = lock.withLock { sockets.toList() }
            listeners.forEach { socket -> socket.deliver(event) }
        }

        private suspend fun request(message: JsonArray) {
            val id = message[1].jsonPrimitive.content
            val filters = message.drop(2).map { Filter.fromJson(it.jsonObject) }
            val matching =
                lock.withLock {
                    subscriptions[id] = filters
                    filters
                        .flatMap { filter ->
                            val hits = stored.values.filter(filter::matches).sortedByDescending { it.createdAt }
                            filter.limit?.let { hits.take(it) } ?: hits
                        }.distinctBy { it.id }
                }
            matching.forEach { reply(eventMessage(id, it)) }
            reply(JsonArray(listOf(JsonPrimitive("EOSE"), JsonPrimitive(id))))
        }

        suspend fun deliver(event: NostrEvent) {
            val ids = lock.withLock { subscriptions.filterValues { filters -> filters.any { it.matches(event) } }.keys.toList() }
            ids.forEach { reply(eventMessage(it, event)) }
        }

        private fun eventMessage(
            subscription: String,
            event: NostrEvent,
        ): JsonArray =
            JsonArray(
                listOf(
                    JsonPrimitive("EVENT"),
                    JsonPrimitive(subscription),
                    kotlinx.serialization.json.Json
                        .parseToJsonElement(event.toJson()),
                ),
            )

        private fun reply(message: JsonArray) {
            toClient.trySend(message.toString())
        }
    }
}
