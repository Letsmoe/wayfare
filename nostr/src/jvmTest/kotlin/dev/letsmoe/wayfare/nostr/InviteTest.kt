package dev.letsmoe.wayfare.nostr

import kotlin.io.encoding.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class InviteTest {
    private val secret = ByteArray(32) { (it * 7).toByte() }
    private val invite = Invite(secret, listOf("wss://relay.damus.io", "wss://nos.lol"), expiresAt = 1_766_300_000)
    private val urlSafe = Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT)

    @Test
    fun `an invite survives encoding to the app link and decoding`() {
        val link = invite.encode()
        assertTrue(link.startsWith("wayfare://join#"))
        assertEquals(invite, Invite.decode(link))
    }

    @Test
    fun `the web link carries the same blob after the fragment`() {
        val web = invite.toWebLink("https://example.github.io/wayfare/")
        assertTrue(web.startsWith("https://example.github.io/wayfare/j#"))
        assertEquals(invite.encode().substringAfter('#'), web.substringAfter('#'))
        assertEquals(invite, Invite.decode(web))
    }

    @Test
    fun `the bare blob and links with surrounding whitespace decode too`() {
        assertEquals(invite, Invite.decode(invite.toBlob()))
        assertEquals(invite, Invite.decode("  ${invite.encode()}\n"))
    }

    @Test
    fun `an invite without relays or expiry round trips`() {
        val minimal = Invite(secret, emptyList())
        assertEquals(minimal, Invite.decode(minimal.encode()))
        assertNull(Invite.decode(minimal.encode()).expiresAt)
    }

    @Test
    fun `an invite fits comfortably in a QR code`() {
        assertTrue(invite.encode().length < 200, "was ${invite.encode().length}")
    }

    @Test
    fun `a changed character fails the checksum`() {
        val blob = invite.toBlob()
        val flipped = blob.replaceRange(10, 11, if (blob[10] == 'A') "B" else "A")
        assertFailsWith<InviteFormatException> { Invite.decode(flipped) }
    }

    @Test
    fun `a truncated invite is rejected`() {
        assertFailsWith<InviteFormatException> { Invite.decode(invite.toBlob().dropLast(6)) }
        assertFailsWith<InviteFormatException> { Invite.decode("wayfare://join#") }
        assertFailsWith<InviteFormatException> { Invite.decode("not an invite at all!") }
    }

    @Test
    fun `fields of unknown types are skipped so newer invites still open`() {
        val body = blobBody() + byteArrayOf(0x09, 3, 1, 2, 3)
        assertEquals(invite, Invite.decode(urlSafe.encode(body + checksumOf(body))))
    }

    @Test
    fun `an invite with an unsupported version is rejected`() {
        val body = blobBody().also { it[2] = 2 }
        assertFailsWith<InviteFormatException> { Invite.decode(urlSafe.encode(body + checksumOf(body))) }
    }

    @Test
    fun `an invite without a game secret is rejected`() {
        val body = byteArrayOf(0x00, 1, 1)
        assertFailsWith<InviteFormatException> { Invite.decode(urlSafe.encode(body + checksumOf(body))) }
    }

    @Test
    fun `an invite naming a relay that is not a websocket URL is rejected`() {
        val relay = "https://evil.example".utf8()
        val body = blobBody() + byteArrayOf(0x04, relay.size.toByte()) + relay
        assertFailsWith<InviteFormatException> { Invite.decode(urlSafe.encode(body + checksumOf(body))) }
    }

    @Test
    fun `decodeOrNull gives null for garbage`() {
        assertNull(Invite.decodeOrNull("garbage"))
    }

    @Test
    fun `an invite is expired only after its expiry time`() {
        assertFalse(invite.isExpired(1_766_300_000))
        assertTrue(invite.isExpired(1_766_300_001))
        assertFalse(Invite(secret, emptyList()).isExpired(Long.MAX_VALUE))
    }

    @Test
    fun `the secret does not show up in toString`() {
        assertFalse(invite.toString().contains(secret.toHex()))
    }

    @Test
    fun `a game secret of the wrong size is refused`() {
        assertFailsWith<IllegalArgumentException> { Invite(ByteArray(16), emptyList()) }
    }

    /** The TLV bytes of [invite] without the checksum: version, secret, two relays, expiry. */
    private fun blobBody(): ByteArray = urlSafe.decode(invite.toBlob()).let { it.copyOfRange(0, it.size - 4) }

    private fun checksumOf(body: ByteArray) = sha256Of(body).copyOfRange(0, 4)
}
