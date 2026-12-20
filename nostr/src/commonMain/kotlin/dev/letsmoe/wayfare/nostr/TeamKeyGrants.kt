package dev.letsmoe.wayfare.nostr

/**
 * Hands a team secret to a teammate: standard NIP-44 between two identity keys. The result is
 * meant to travel inside a game envelope, so relays never see it even in encrypted form on its own.
 */
public object TeamKeyGrants {
    /** Encrypts [teamSecret] from [sender] to the player with x-only public key [recipientPublicKeyHex]. */
    public fun encrypt(
        teamSecret: ByteArray,
        sender: KeyPair,
        recipientPublicKeyHex: String,
    ): String {
        val key = Nip44.conversationKey(sender.secretBytes(), recipientPublicKeyHex.hexToBytes())
        return Nip44.encrypt(teamSecret.toHex(), key)
    }

    /** Decrypts a grant from the player [senderPublicKeyHex]; throws [Nip44Exception] if it is not for [recipient]. */
    public fun decrypt(
        grant: String,
        recipient: KeyPair,
        senderPublicKeyHex: String,
    ): ByteArray {
        val key = Nip44.conversationKey(recipient.secretBytes(), senderPublicKeyHex.hexToBytes())
        return try {
            Nip44.decrypt(grant, key).hexToBytes()
        } catch (e: IllegalArgumentException) {
            throw Nip44Exception("grant does not contain a team secret", e)
        }
    }
}
