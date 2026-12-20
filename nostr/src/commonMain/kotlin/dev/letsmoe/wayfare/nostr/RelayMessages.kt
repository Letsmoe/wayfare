package dev.letsmoe.wayfare.nostr

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive

/** A message from a relay, NIP-01 and NIP-42. */
internal sealed interface RelayMessage {
    data class Event(
        val subscriptionId: String,
        val event: NostrEvent,
    ) : RelayMessage

    data class EndOfStoredEvents(
        val subscriptionId: String,
    ) : RelayMessage

    data class Ok(
        val eventId: String,
        val accepted: Boolean,
        val message: String,
    ) : RelayMessage

    data class Notice(
        val message: String,
    ) : RelayMessage

    data class Closed(
        val subscriptionId: String,
        val message: String,
    ) : RelayMessage

    data class Auth(
        val challenge: String,
    ) : RelayMessage

    companion object {
        /** Parses one frame; null for anything malformed or of a type this client does not use. */
        fun parse(text: String): RelayMessage? =
            runCatching {
                val array = wireJson.parseToJsonElement(text).jsonArray
                when (array[0].jsonPrimitive.content) {
                    "EVENT" -> Event(array.string(1), wireJson.decodeFromJsonElement(NostrEvent.serializer(), array[2]))
                    "EOSE" -> EndOfStoredEvents(array.string(1))
                    "OK" -> Ok(array.string(1), array[2].jsonPrimitive.booleanOrNull ?: false, array.stringOrEmpty(3))
                    "NOTICE" -> Notice(array.string(1))
                    "CLOSED" -> Closed(array.string(1), array.stringOrEmpty(2))
                    "AUTH" -> Auth(array.string(1))
                    else -> null
                }
            }.getOrNull()
    }
}

private fun JsonArray.string(index: Int): String = this[index].jsonPrimitive.content

private fun JsonArray.stringOrEmpty(index: Int): String = getOrNull(index)?.jsonPrimitive?.contentOrNull.orEmpty()

/** The text frames this client sends. */
internal object ClientMessage {
    fun event(event: NostrEvent): String =
        array(JsonPrimitive("EVENT"), wireJson.encodeToJsonElement(NostrEvent.serializer(), event))

    fun auth(event: NostrEvent): String =
        array(JsonPrimitive("AUTH"), wireJson.encodeToJsonElement(NostrEvent.serializer(), event))

    fun request(
        subscriptionId: String,
        filters: List<Filter>,
    ): String = array(JsonPrimitive("REQ"), JsonPrimitive(subscriptionId), *filters.map { it.toJson() }.toTypedArray())

    fun close(subscriptionId: String): String = array(JsonPrimitive("CLOSE"), JsonPrimitive(subscriptionId))

    private fun array(vararg elements: JsonElement): String = JsonArray(elements.toList()).toString()
}
