package dev.letsmoe.wayfare.nostr

import fr.acinq.secp256k1.Secp256k1

private const val KEY_SIZE = 32

/**
 * A secp256k1 key pair in the form Nostr uses: a 32-byte secret and the 32-byte x-only public key
 * (BIP-340). The public key is what appears as `pubkey` in events.
 */
public class KeyPair private constructor(
    secretKey: ByteArray,
    publicKey: ByteArray,
) {
    private val secret = secretKey.copyOf()
    private val xOnly = publicKey.copyOf()

    /** The x-only public key, 32 bytes. */
    public val publicKey: ByteArray get() = xOnly.copyOf()

    /** The x-only public key as lowercase hex, as it appears in events. */
    public val publicKeyHex: String get() = xOnly.toHex()

    /** A copy of the 32-byte secret, for wrapping it in platform key storage. Keep it out of logs. */
    public val secretKey: ByteArray get() = secret.copyOf()

    internal fun secretBytes(): ByteArray = secret

    // Never print the secret, even by accident in a log line.
    override fun toString(): String = "KeyPair(publicKey=$publicKeyHex)"

    public companion object {
        /** A new key pair from the platform's secure random source. */
        public fun generate(): KeyPair {
            while (true) {
                val candidate = randomBytes(KEY_SIZE)
                // Almost every 32-byte value is a valid key; the rest (zero, >= curve order) are skipped.
                if (Secp256k1.secKeyVerify(candidate)) return fromSecret(candidate)
            }
        }

        /** The key pair for [secretKey]; throws [IllegalArgumentException] if it is not a valid secret. */
        public fun fromSecret(secretKey: ByteArray): KeyPair {
            require(
                secretKey.size == KEY_SIZE && Secp256k1.secKeyVerify(secretKey),
            ) { "not a valid secp256k1 secret key" }
            // pubkeyCreate returns the uncompressed point (0x04 || x || y); x-only drops the prefix and y.
            val uncompressed = Secp256k1.pubkeyCreate(secretKey)
            return KeyPair(secretKey, uncompressed.copyOfRange(1, 1 + KEY_SIZE))
        }

        /** The key pair for a hex-encoded secret. */
        public fun fromSecretHex(secretKeyHex: String): KeyPair = fromSecret(secretKeyHex.hexToBytes())
    }
}
