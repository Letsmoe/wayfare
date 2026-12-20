package dev.letsmoe.wayfare.nostr

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** Runs the official NIP-44 v2 vectors (see resources/NIP44-VECTORS-SOURCE.txt). */
class Nip44VectorsTest {
    private val vectors: JsonObject =
        Json
            .parseToJsonElement(
                checkNotNull(javaClass.getResourceAsStream("/nip44.vectors.json")) { "vectors file missing" }
                    .readBytes()
                    .decodeToString(),
            ).jsonObject["v2"]!!
            .jsonObject

    private val valid get() = vectors["valid"]!!.jsonObject
    private val invalid get() = vectors["invalid"]!!.jsonObject

    private fun JsonObject.text(key: String) = getValue(key).jsonPrimitive.content

    private fun JsonObject.list(key: String): JsonArray = getValue(key).jsonArray

    private fun conversationKey(
        secretHex: String,
        publicHex: String,
    ) = Nip44.conversationKey(secretHex.hexToBytes(), publicHex.hexToBytes())

    @Test
    fun `the conversation key matches the official vectors`() {
        for (case in valid.list("get_conversation_key").map { it.jsonObject }) {
            assertEquals(
                case.text("conversation_key"),
                conversationKey(case.text("sec1"), case.text("pub2")).toHex(),
                "sec1=${case.text("sec1")}",
            )
        }
    }

    @Test
    fun `message keys are derived from the conversation key and nonce as the vectors say`() {
        val set = valid.getValue("get_message_keys").jsonObject
        val conversationKey = set.text("conversation_key").hexToBytes()
        for (case in set.list("keys").map { it.jsonObject }) {
            val keys = Nip44.messageKeys(conversationKey, case.text("nonce").hexToBytes())
            assertEquals(case.text("chacha_key"), keys.chachaKey.toHex())
            assertEquals(case.text("chacha_nonce"), keys.chachaNonce.toHex())
            assertEquals(case.text("hmac_key"), keys.hmacKey.toHex())
        }
    }

    @Test
    fun `padded lengths match the official vectors`() {
        for (case in valid.list("calc_padded_len").map { it.jsonArray }) {
            assertEquals(case[1].jsonPrimitive.int, Nip44.paddedLength(case[0].jsonPrimitive.int), "length ${case[0]}")
        }
    }

    @Test
    fun `encryption with the vector nonce reproduces the vector payload and decryption reads it back`() {
        for (case in valid.list("encrypt_decrypt").map { it.jsonObject }) {
            val key = conversationKey(case.text("sec1"), publicKeyOf(case.text("sec2")))
            assertEquals(case.text("conversation_key"), key.toHex())
            // The conversation key is symmetric: the other side derives the same one.
            assertContentEquals(key, conversationKey(case.text("sec2"), publicKeyOf(case.text("sec1"))))

            val payload = Nip44.encrypt(case.text("plaintext"), key, case.text("nonce").hexToBytes())
            assertEquals(case.text("payload"), payload)
            assertEquals(case.text("plaintext"), Nip44.decrypt(case.text("payload"), key))
        }
    }

    @Test
    fun `long messages match the vector checksums`() {
        for (case in valid.list("encrypt_decrypt_long_msg").map { it.jsonObject }) {
            val key = case.text("conversation_key").hexToBytes()
            val plaintext = case.text("pattern").repeat(case.text("repeat").toInt())
            assertEquals(case.text("plaintext_sha256"), sha256Of(plaintext.utf8()).toHex())

            val payload = Nip44.encrypt(plaintext, key, case.text("nonce").hexToBytes())
            assertEquals(case.text("payload_sha256"), sha256Of(payload.utf8()).toHex())
            assertEquals(plaintext, Nip44.decrypt(payload, key))
        }
    }

    @Test
    fun `plaintext lengths outside 1 to 65535 bytes are refused`() {
        val key = ByteArray(32) { 7 }
        for (length in invalid.list("encrypt_msg_lengths").map { it.jsonPrimitive.int }) {
            assertFailsWith<IllegalArgumentException>("length $length") { Nip44.encrypt("x".repeat(length), key) }
        }
        assertFailsWith<IllegalArgumentException> { Nip44.encrypt("", key) }
    }

    @Test
    fun `invalid keys are refused when deriving a conversation key`() {
        for (case in invalid.list("get_conversation_key").map { it.jsonObject }) {
            assertFailsWith<Nip44Exception>(case.text("note")) { conversationKey(case.text("sec1"), case.text("pub2")) }
        }
    }

    @Test
    fun `invalid payloads are refused on decryption`() {
        for (case in invalid.list("decrypt").map { it.jsonObject }) {
            assertFailsWith<Nip44Exception>(case.text("note")) {
                Nip44.decrypt(case.text("payload"), case.text("conversation_key").hexToBytes())
            }
        }
    }

    @Test
    fun `a payload with a single flipped bit fails authentication`() {
        val key = ByteArray(32) { 9 }
        val payload = Nip44.encrypt("attack at dawn", key).toCharArray()
        // Flip a character in the middle of the base64 text, inside the ciphertext.
        payload[payload.size / 2] = if (payload[payload.size / 2] == 'A') 'B' else 'A'
        assertFailsWith<Nip44Exception> { Nip44.decrypt(payload.concatToString(), key) }
    }

    @Test
    fun `ciphertexts of equal length messages share a size bucket`() {
        val key = ByteArray(32) { 3 }
        assertEquals(Nip44.encrypt("a", key).length, Nip44.encrypt("a".repeat(32), key).length)
    }

    private fun publicKeyOf(secretHex: String) = KeyPair.fromSecretHex(secretHex).publicKeyHex
}
