package dev.letsmoe.wayfare.nostr

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertFailsWith

class TeamKeyGrantsTest {
    private val granter = KeyPair.generate()
    private val teammate = KeyPair.generate()
    private val teamSecret = ByteArray(32) { (it * 3).toByte() }

    @Test
    fun `a teammate can read a team secret granted to their identity key`() {
        val grant = TeamKeyGrants.encrypt(teamSecret, granter, teammate.publicKeyHex)
        assertContentEquals(teamSecret, TeamKeyGrants.decrypt(grant, teammate, granter.publicKeyHex))
    }

    @Test
    fun `a team secret granted to one player cannot be read by another`() {
        val grant = TeamKeyGrants.encrypt(teamSecret, granter, teammate.publicKeyHex)
        assertFailsWith<Nip44Exception> { TeamKeyGrants.decrypt(grant, KeyPair.generate(), granter.publicKeyHex) }
    }

    @Test
    fun `a grant claimed to come from someone else does not decrypt`() {
        val grant = TeamKeyGrants.encrypt(teamSecret, granter, teammate.publicKeyHex)
        assertFailsWith<Nip44Exception> { TeamKeyGrants.decrypt(grant, teammate, KeyPair.generate().publicKeyHex) }
    }

    @Test
    fun `a granted secret derives the same team key as the original`() {
        val grant = TeamKeyGrants.encrypt(teamSecret, granter, teammate.publicKeyHex)
        val received = TeamKeys.fromSecret(TeamKeyGrants.decrypt(grant, teammate, granter.publicKeyHex))
        val game = GameKeys.fromSecret(ByteArray(32) { 1 })
        val inner = NostrEvent.sign(granter, 1_766_230_000, 1, content = "secret move")
        val sealed = Envelope.seal(inner, game, TeamKeys.fromSecret(teamSecret), 1_766_230_000)
        assertContentEquals(listOf(inner), listOfNotNull(Envelope.open(sealed, game, listOf(received))?.event))
    }
}
