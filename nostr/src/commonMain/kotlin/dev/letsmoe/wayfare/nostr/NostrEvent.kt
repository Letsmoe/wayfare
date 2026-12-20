package dev.letsmoe.wayfare.nostr

import fr.acinq.secp256k1.Secp256k1
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

private const val ID_SIZE = 32
private const val SIGNATURE_SIZE = 64

internal val wireJson = Json { ignoreUnknownKeys = true }

/**
 * A NIP-01 event: [id] is the SHA-256 of the canonical serialization of the other fields, and
 * [sig] is a BIP-340 Schnorr signature of [id] by [pubkey].
 */
@Serializable
public data class NostrEvent(
    val id: String,
    val pubkey: String,
    @SerialName("created_at") val createdAt: Long,
    val kind: Int,
    val tags: List<List<String>>,
    val content: String,
    val sig: String,
) {
    /** The event id these fields should have, per NIP-01. */
    public fun computeId(): String = computeEventId(pubkey, createdAt, kind, tags, content)

    /** True when [id] matches the fields and [sig] is a valid signature of it by [pubkey]. */
    public fun verify(): Boolean {
        if (computeId() != id) return false
        return runCatching {
            val signature = sig.hexToBytes()
            val key = pubkey.hexToBytes()
            signature.size == SIGNATURE_SIZE && key.size == KEY_BYTES &&
                Secp256k1.verifySchnorr(signature, id.hexToBytes(), key)
        }.getOrDefault(false)
    }

    /** The values of every tag called [name], in order (the second element of each such tag). */
    public fun tagValues(name: String): List<String> = tags.filter { it.size >= 2 && it[0] == name }.map { it[1] }

    /** The event as the JSON object relays and other clients expect. */
    public fun toJson(): String = wireJson.encodeToString(serializer(), this)

    public companion object {
        /** Builds and signs an event with [keyPair]. */
        public fun sign(
            keyPair: KeyPair,
            createdAt: Long,
            kind: Int,
            tags: List<List<String>> = emptyList(),
            content: String = "",
        ): NostrEvent {
            val id = computeEventId(keyPair.publicKeyHex, createdAt, kind, tags, content)
            // Fresh auxiliary randomness makes the signature unpredictable and hardens against fault attacks.
            val signature = Secp256k1.signSchnorr(id.hexToBytes(), keyPair.secretBytes(), randomBytes(ID_SIZE))
            return NostrEvent(id, keyPair.publicKeyHex, createdAt, kind, tags, content, signature.toHex())
        }

        /** Parses an event; throws [kotlinx.serialization.SerializationException] if it is malformed. */
        public fun fromJson(json: String): NostrEvent = wireJson.decodeFromString(serializer(), json)
    }
}

private const val KEY_BYTES = 32

private fun computeEventId(
    pubkey: String,
    createdAt: Long,
    kind: Int,
    tags: List<List<String>>,
    content: String,
): String = sha256Of(serializeForId(pubkey, createdAt, kind, tags, content).utf8()).toHex()

/**
 * The NIP-01 id preimage: `[0,pubkey,created_at,kind,tags,content]` with no whitespace. NIP-01
 * escapes only a fixed set of characters, which is narrower than what general JSON encoders do, so
 * the string is built by hand to keep ids identical across implementations.
 */
internal fun serializeForId(
    pubkey: String,
    createdAt: Long,
    kind: Int,
    tags: List<List<String>>,
    content: String,
): String =
    buildString {
        append("[0,")
        appendQuoted(pubkey)
        append(',')
            .append(createdAt)
            .append(',')
            .append(kind)
            .append(',')
        append('[')
        tags.forEachIndexed { tagIndex, tag ->
            if (tagIndex > 0) append(',')
            append('[')
            tag.forEachIndexed { i, value ->
                if (i > 0) append(',')
                appendQuoted(value)
            }
            append(']')
        }
        append("],")
        appendQuoted(content)
        append(']')
    }

private fun StringBuilder.appendQuoted(value: String) {
    append('"')
    for (c in value) {
        when (c) {
            '"' -> append("\\\"")
            '\\' -> append("\\\\")
            '\n' -> append("\\n")
            '\r' -> append("\\r")
            '\t' -> append("\\t")
            '\b' -> append("\\b")
            '\u000C' -> append("\\f")
            else -> append(c)
        }
    }
    append('"')
}
