package dev.letsmoe.wayfare.nostr

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class NostrEventTest {
    private val key = KeyPair.fromSecretHex("0000000000000000000000000000000000000000000000000000000000000001")

    @Test
    fun `the public key of secret one is the secp256k1 generator`() {
        assertEquals("79be667ef9dcbbac55a06295ce870b07029bfcdb2dce28d959f2815b16f81798", key.publicKeyHex)
    }

    @Test
    fun `a signed event verifies and survives a trip through JSON`() {
        val event = NostrEvent.sign(key, 1_700_000_000, 1, listOf(listOf("t", "hello")), "hi")
        assertTrue(event.verify())
        assertEquals(event, NostrEvent.fromJson(event.toJson()))
        assertTrue(NostrEvent.fromJson(event.toJson()).verify())
    }

    @Test
    fun `changing any signed field invalidates the event`() {
        val event = NostrEvent.sign(key, 1_700_000_000, 1, listOf(listOf("t", "hello")), "hi")
        assertFalse(event.copy(content = "ho").verify())
        assertFalse(event.copy(createdAt = event.createdAt + 1).verify())
        assertFalse(event.copy(tags = emptyList()).verify())
    }

    @Test
    fun `a signature from another key is rejected even when the id is right`() {
        val event = NostrEvent.sign(key, 1_700_000_000, 1, content = "hi")
        val forged = NostrEvent.sign(KeyPair.generate(), 1_700_000_000, 1, content = "hi")
        assertFalse(event.copy(sig = forged.sig).verify())
    }

    @Test
    fun `malformed hex in an event verifies as false instead of throwing`() {
        val event = NostrEvent.sign(key, 1_700_000_000, 1, content = "hi")
        assertFalse(event.copy(sig = "zz").verify())
        assertFalse(event.copy(pubkey = "abc").verify())
    }

    // The escape sequences are the subject of this test, so raw strings would hide what is being checked.
    @Suppress("StringShouldBeRawString")
    @Test
    fun `the id preimage escapes only the characters NIP-01 names`() {
        val preimage = serializeForId("ab", 5, 1, listOf(listOf("t", "x\"y")), "line\nbreak \\ tab\t \u0001 é")
        assertEquals("[0,\"ab\",5,1,[[\"t\",\"x\\\"y\"]],\"line\\nbreak \\\\ tab\\t \u0001 é\"]", preimage)
    }

    @Test
    fun `the id is the SHA-256 of the preimage`() {
        val event = NostrEvent.sign(key, 1_700_000_000, 1, content = "hi")
        val expected = sha256Of(serializeForId(key.publicKeyHex, 1_700_000_000, 1, emptyList(), "hi").utf8()).toHex()
        assertEquals(expected, event.id)
    }

    @Test
    fun `unknown fields from relays are ignored`() {
        val event = NostrEvent.sign(key, 1_700_000_000, 1, content = "hi")
        val withExtra = event.toJson().dropLast(1) + ""","relay_hint":"wss://x"}"""
        assertEquals(event, NostrEvent.fromJson(withExtra))
    }

    @Test
    fun `generated keys are distinct and secrets stay out of toString`() {
        val a = KeyPair.generate()
        assertNotEquals(a.publicKeyHex, KeyPair.generate().publicKeyHex)
        assertFalse(a.toString().contains(a.secretKey.toHex()))
    }

    @Test
    fun `an invalid secret is refused`() {
        assertFailsWith<IllegalArgumentException> { KeyPair.fromSecret(ByteArray(32)) }
        assertFailsWith<IllegalArgumentException> { KeyPair.fromSecret(ByteArray(31) { 1 }) }
    }
}
