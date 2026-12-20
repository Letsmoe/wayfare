package dev.letsmoe.wayfare.nostr

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

/**
 * A NIP-01 subscription filter. Every field that is set must match; [tags] maps a single-letter tag
 * name (without the `#`) to the accepted values.
 */
public data class Filter(
    val ids: List<String>? = null,
    val authors: List<String>? = null,
    val kinds: List<Int>? = null,
    val tags: Map<String, List<String>> = emptyMap(),
    val since: Long? = null,
    val until: Long? = null,
    val limit: Int? = null,
) {
    /** True when [event] satisfies everything except [limit], which only a relay can apply. */
    public fun matches(event: NostrEvent): Boolean =
        (ids == null || event.id in ids) &&
            (authors == null || event.pubkey in authors) &&
            (kinds == null || event.kind in kinds) &&
            (since == null || event.createdAt >= since) &&
            (until == null || event.createdAt <= until) &&
            tags.all { (name, values) -> event.tagValues(name).any { it in values } }

    internal fun toJson(): JsonObject =
        buildMap<String, JsonElement> {
            ids?.let { put("ids", it.toJsonArray()) }
            authors?.let { put("authors", it.toJsonArray()) }
            kinds?.let { list -> put("kinds", JsonArray(list.map { JsonPrimitive(it) })) }
            tags.forEach { (name, values) -> put("#$name", values.toJsonArray()) }
            since?.let { put("since", JsonPrimitive(it)) }
            until?.let { put("until", JsonPrimitive(it)) }
            limit?.let { put("limit", JsonPrimitive(it)) }
        }.let(::JsonObject)

    internal companion object {
        fun fromJson(json: JsonObject): Filter =
            Filter(
                ids = json.strings("ids"),
                authors = json.strings("authors"),
                kinds = json["kinds"]?.jsonArray?.map { it.jsonPrimitive.content.toInt() },
                tags =
                    json.entries
                        .filter { it.key.startsWith("#") }
                        .associate { (key, value) ->
                            key.removePrefix("#") to
                                value.jsonArray.map { it.jsonPrimitive.content }
                        },
                since = json["since"]?.jsonPrimitive?.longOrNull,
                until = json["until"]?.jsonPrimitive?.longOrNull,
                limit = json["limit"]?.jsonPrimitive?.intOrNull,
            )

        private fun JsonObject.strings(key: String): List<String>? =
            this[key]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull }
    }
}

private fun List<String>.toJsonArray(): JsonArray = JsonArray(map { JsonPrimitive(it) })
