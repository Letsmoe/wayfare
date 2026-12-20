package dev.letsmoe.wayfare.nostr

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EnvelopeTest {
    private val now = 1_766_230_000L
    private val player = KeyPair.generate()
    private val game = GameKeys.fromSecret(ByteArray(32) { it.toByte() })
    private val redTeam = TeamKeys.fromSecret(ByteArray(32) { (it + 100).toByte() })
    private val blueTeam = TeamKeys.fromSecret(ByteArray(32) { (it + 200).toByte() })

    private fun innerEvent(content: String = """{"v":1,"type":"action"}""") =
        NostrEvent.sign(player, now, kind = 1, tags = listOf(listOf("seq", "1")), content = content)

    @Test
    fun `an event sealed for a game opens with that game's key and keeps its signature`() {
        val inner = innerEvent()
        val opened = Envelope.open(Envelope.seal(inner, game, now = now), game)
        assertEquals(OpenedEvent(inner, teamScoped = false), opened)
    }

    @Test
    fun `an event sealed for one game cannot be opened with another game's key`() {
        val sealed = Envelope.seal(innerEvent(), game, now = now)
        assertNull(Envelope.open(sealed, GameKeys.fromSecret(ByteArray(32) { 99 })))
    }

    @Test
    fun `a team event opens for a member and is reported as team scoped`() {
        val inner = innerEvent()
        val sealed = Envelope.seal(inner, game, team = redTeam, now = now)
        assertEquals(OpenedEvent(inner, teamScoped = true), Envelope.open(sealed, game, listOf(redTeam)))
    }

    @Test
    fun `a team event opens when the right team is among several`() {
        val inner = innerEvent()
        val sealed = Envelope.seal(inner, game, team = blueTeam, now = now)
        assertEquals(inner, Envelope.open(sealed, game, listOf(redTeam, blueTeam))?.event)
    }

    @Test
    fun `a team event cannot be read by another team or by someone with no team key`() {
        val sealed = Envelope.seal(innerEvent(), game, team = redTeam, now = now)
        assertNull(Envelope.open(sealed, game, listOf(blueTeam)))
        assertNull(Envelope.open(sealed, game))
    }

    @Test
    fun `an event whose content was altered on the relay is not opened`() {
        val sealed = Envelope.seal(innerEvent(), game, now = now)
        val tampered = sealed.copy(content = sealed.content.dropLast(8) + "AAAAAAAA")
        assertNull(Envelope.open(tampered, game))
    }

    @Test
    fun `a sealed event whose inner signature is wrong is not opened`() {
        val forged = innerEvent().let { it.copy(content = "something else entirely") }
        assertFalse(forged.verify())
        assertNull(Envelope.open(Envelope.seal(forged, game, now = now), game))
        assertNull(Envelope.open(Envelope.seal(forged, game, team = redTeam, now = now), game, listOf(redTeam)))
    }

    @Test
    fun `an inner event signed by someone else's key under the claimed author is not opened`() {
        val other = KeyPair.generate()
        val real = innerEvent()
        val impostor = real.copy(sig = NostrEvent.sign(other, now, 1, real.tags, real.content).sig)
        assertNull(Envelope.open(Envelope.seal(impostor, game, now = now), game))
    }

    @Test
    fun `an event of another kind is ignored even if its content decrypts`() {
        val sealed = Envelope.seal(innerEvent(), game, now = now)
        assertNull(Envelope.open(sealed.copy(kind = 1), game))
    }

    @Test
    fun `the outer event shows relays only a throwaway author, the kind, an hourly tag and an expiry`() {
        val inner = innerEvent()
        val sealed = Envelope.seal(inner, game, now = now)

        assertTrue(sealed.verify())
        assertEquals(WAYFARE_KIND, sealed.kind)
        assertEquals(now, sealed.createdAt)
        assertEquals(
            listOf(
                listOf("h", windowTag(game, windowIndex(now))),
                listOf("expiration", (now + 30L * 24 * 3600).toString()),
            ),
            sealed.tags,
        )
        assertNotEquals(player.publicKeyHex, sealed.pubkey)
        assertFalse(sealed.content.contains(inner.id))
        assertFalse(sealed.toJson().contains(player.publicKeyHex))
    }

    @Test
    fun `every sealed event is signed by a different throwaway key`() {
        val inner = innerEvent()
        val first = Envelope.seal(inner, game, now = now)
        val second = Envelope.seal(inner, game, now = now)
        assertNotEquals(first.pubkey, second.pubkey)
        assertNotEquals(first.id, second.id)
    }

    @Test
    fun `outer events of different teams are the same size to a relay`() {
        val inner = innerEvent(content = "x")
        val red = Envelope.seal(inner, game, team = redTeam, now = now)
        val blue = Envelope.seal(inner, game, team = blueTeam, now = now)
        assertEquals(red.content.length, blue.content.length)
        assertEquals(red.tags.map { it[0] }, blue.tags.map { it[0] })
    }

    @Test
    fun `the window tag changes every hour and differs between games`() {
        val hour = windowTag(game, windowIndex(now))
        assertEquals(hour, windowTag(game, windowIndex(now + 10)))
        assertNotEquals(hour, windowTag(game, windowIndex(now) + 1))
        assertNotEquals(hour, windowTag(GameKeys.fromSecret(ByteArray(32) { 5 }), windowIndex(now)))
        assertEquals(64, hour.length)
    }

    @Test
    fun `window indexes are whole hours since the epoch`() {
        assertEquals(0, windowIndex(3599))
        assertEquals(1, windowIndex(3600))
        assertEquals(now / 3600, windowIndex(now))
    }

    @Test
    fun `game keys are deterministic and independent of each other`() {
        val again = GameKeys.fromSecret(ByteArray(32) { it.toByte() })
        assertEquals(game.gameId, again.gameId)
        assertEquals(32, game.gameId.length)
        assertTrue(game.encryptionKey.contentEquals(again.encryptionKey))
        assertFalse(game.encryptionKey.contentEquals(game.tagKey))
        assertNotNull(Envelope.open(Envelope.seal(innerEvent(), again, now = now), game))
    }
}
