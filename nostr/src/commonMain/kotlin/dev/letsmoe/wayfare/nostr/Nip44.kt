package dev.letsmoe.wayfare.nostr

import com.vitorpamplona.crypto.chacha.ChaCha20
import com.vitorpamplona.crypto.equalsConstantTime
import fr.acinq.secp256k1.Secp256k1
import kotlin.io.encoding.Base64

/** Thrown when a NIP-44 payload or key is invalid; the message never contains key material. */
public class Nip44Exception(
    message: String,
    cause: Throwable? = null,
) : Exception(message, cause)

private const val VERSION: Byte = 2
private const val NONCE_SIZE = 32
private const val MAC_SIZE = 32
private const val CHACHA_KEY_SIZE = 32
private const val CHACHA_NONCE_SIZE = 12
private const val MIN_PLAINTEXT = 1
private const val MAX_PLAINTEXT = 65535
private const val LENGTH_PREFIX = 2
private const val MIN_PADDED = 32
private const val MIN_BASE64_LENGTH = 132
private const val MAX_BASE64_LENGTH = 87472
private const val MIN_RAW_LENGTH = 99
private const val MAX_RAW_LENGTH = 65603
private const val SHORT_CHUNK_LIMIT = 256
private const val SHORT_CHUNK = 32
private const val CHUNK_DIVISOR = 8
private val SALT = "nip44-v2".utf8()

/**
 * NIP-44 version 2 encryption: ChaCha20 with an HMAC-SHA256 over the ciphertext, a per-message key
 * derived with HKDF from a 32-byte conversation key, and length padding so ciphertext sizes only
 * reveal a coarse bucket.
 *
 * The conversation key normally comes from [conversationKey] (an ECDH between two identities), but
 * the game envelope derives one from a shared secret instead. See `Envelope`.
 */
public object Nip44 {
    /**
     * The conversation key between [privateKey] and the x-only [publicKey] (32 bytes each): the
     * ECDH x-coordinate, run through HKDF-extract with the salt `nip44-v2`. Symmetric: swapping
     * the roles of the two key pairs gives the same key.
     */
    public fun conversationKey(
        privateKey: ByteArray,
        publicKey: ByteArray,
    ): ByteArray {
        ensure(publicKey.size == CHACHA_KEY_SIZE) { "public key must be 32 bytes" }
        // Multiplying the (even-y lifted) public point by the secret gives the shared point; only x is used.
        val shared = catching { Secp256k1.pubKeyTweakMul(byteArrayOf(2) + publicKey, privateKey) }
        ensure(shared.isSuccess) { "invalid key for ECDH" }
        return hkdfExtract(shared.getOrThrow().copyOfRange(1, 1 + CHACHA_KEY_SIZE), SALT)
    }

    /** Derives the conversation key from a symmetric 32-byte secret, for keys both sides already share. */
    public fun conversationKeyFromSecret(secret: ByteArray): ByteArray = hkdfExtract(secret, SALT)

    /**
     * Encrypts [plaintext] (1 to 65535 UTF-8 bytes) and returns the base64 payload. [nonce] must be
     * 32 random bytes and must never repeat under one key; the default is right outside of tests.
     */
    public fun encrypt(
        plaintext: String,
        conversationKey: ByteArray,
        nonce: ByteArray = randomBytes(NONCE_SIZE),
    ): String {
        require(nonce.size == NONCE_SIZE) { "nonce must be 32 bytes" }
        val keys = messageKeys(conversationKey, nonce)
        val ciphertext = ChaCha20.encrypt(pad(plaintext), keys.chachaNonce, keys.chachaKey)
        val mac = hmacSha256(keys.hmacKey, nonce, ciphertext)
        return Base64.encode(byteArrayOf(VERSION) + nonce + ciphertext + mac)
    }

    /** Decrypts a payload from [encrypt]; throws [Nip44Exception] if it is malformed or fails authentication. */
    public fun decrypt(
        payload: String,
        conversationKey: ByteArray,
    ): String {
        val raw = decodePayload(payload)
        val nonce = raw.copyOfRange(1, 1 + NONCE_SIZE)
        val ciphertext = raw.copyOfRange(1 + NONCE_SIZE, raw.size - MAC_SIZE)
        val mac = raw.copyOfRange(raw.size - MAC_SIZE, raw.size)
        val keys = messageKeys(conversationKey, nonce)
        // Constant time, so response timing cannot be used to forge a valid MAC byte by byte.
        ensure(hmacSha256(keys.hmacKey, nonce, ciphertext).equalsConstantTime(mac)) { "invalid MAC" }
        return unpad(ChaCha20.decrypt(ciphertext, keys.chachaNonce, keys.chachaKey))
    }

    /** The padded length NIP-44 gives a plaintext of [unpaddedLength] bytes. */
    public fun paddedLength(unpaddedLength: Int): Int {
        require(unpaddedLength >= MIN_PLAINTEXT) { "plaintext length must be positive" }
        if (unpaddedLength <= MIN_PADDED) return MIN_PADDED
        val exponent = Int.SIZE_BITS - (unpaddedLength - 1).countLeadingZeroBits()
        val power = 1 shl exponent
        val chunk = if (power <= SHORT_CHUNK_LIMIT) SHORT_CHUNK else power / CHUNK_DIVISOR
        return chunk * ((unpaddedLength - 1) / chunk + 1)
    }

    internal class MessageKeys(
        val chachaKey: ByteArray,
        val chachaNonce: ByteArray,
        val hmacKey: ByteArray,
    )

    internal fun messageKeys(
        conversationKey: ByteArray,
        nonce: ByteArray,
    ): MessageKeys {
        ensure(conversationKey.size == CHACHA_KEY_SIZE) { "invalid conversation key length" }
        val expanded = hkdfExpand(conversationKey, nonce, CHACHA_KEY_SIZE + CHACHA_NONCE_SIZE + CHACHA_KEY_SIZE)
        return MessageKeys(
            chachaKey = expanded.copyOfRange(0, CHACHA_KEY_SIZE),
            chachaNonce = expanded.copyOfRange(CHACHA_KEY_SIZE, CHACHA_KEY_SIZE + CHACHA_NONCE_SIZE),
            hmacKey = expanded.copyOfRange(CHACHA_KEY_SIZE + CHACHA_NONCE_SIZE, expanded.size),
        )
    }

    private fun pad(plaintext: String): ByteArray {
        val bytes = plaintext.utf8()
        require(bytes.size in MIN_PLAINTEXT..MAX_PLAINTEXT) { "plaintext must be 1 to 65535 bytes" }
        val padded = ByteArray(LENGTH_PREFIX + paddedLength(bytes.size))
        padded[0] = (bytes.size shr 8).toByte()
        padded[1] = bytes.size.toByte()
        bytes.copyInto(padded, LENGTH_PREFIX)
        return padded
    }

    private fun unpad(padded: ByteArray): String {
        val length = ((padded[0].toInt() and 0xFF) shl 8) or (padded[1].toInt() and 0xFF)
        val valid =
            length in MIN_PLAINTEXT..MAX_PLAINTEXT &&
                padded.size == LENGTH_PREFIX + paddedLength(length)
        ensure(valid) { "invalid padding" }
        return padded.copyOfRange(LENGTH_PREFIX, LENGTH_PREFIX + length).decodeToString()
    }

    private fun decodePayload(payload: String): ByteArray {
        ensure(!payload.startsWith("#")) { "unsupported encryption version" }
        ensure(payload.length in MIN_BASE64_LENGTH..MAX_BASE64_LENGTH) { "invalid payload length" }
        val decoded = catching { Base64.decode(payload) }
        ensure(decoded.isSuccess) { "invalid base64" }
        val raw = decoded.getOrThrow()
        ensure(raw.size in MIN_RAW_LENGTH..MAX_RAW_LENGTH) { "invalid data length" }
        ensure(raw[0] == VERSION) { "unknown encryption version" }
        return raw
    }

    private inline fun ensure(
        condition: Boolean,
        message: () -> String,
    ) {
        if (!condition) throw Nip44Exception(message())
    }
}
