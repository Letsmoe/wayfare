package dev.letsmoe.wayfare.nostr

import com.vitorpamplona.crypto.kdf.Hkdf
import com.vitorpamplona.crypto.mac.MacInstance
import com.vitorpamplona.crypto.random.RandomInstance
import com.vitorpamplona.crypto.sha2.sha256

// Thin wrappers so the rest of the module names what it does (HMAC, HKDF) instead of how the
// crypto library spells it.

private const val HMAC_SHA256 = "HmacSHA256"

private val hkdf = Hkdf(HMAC_SHA256)

internal fun sha256Of(data: ByteArray): ByteArray = sha256(data)

internal fun hmacSha256(
    key: ByteArray,
    vararg parts: ByteArray,
): ByteArray {
    val mac = MacInstance(HMAC_SHA256, key)
    parts.forEach { mac.update(it) }
    return mac.doFinal()
}

internal fun hkdfExtract(
    inputKey: ByteArray,
    salt: ByteArray,
): ByteArray = hkdf.extract(inputKey, salt)

internal fun hkdfExpand(
    pseudoRandomKey: ByteArray,
    info: ByteArray,
    length: Int,
): ByteArray = hkdf.expand(pseudoRandomKey, info, length)

internal fun randomBytes(size: Int): ByteArray = RandomInstance.bytes(size)

@OptIn(ExperimentalStdlibApi::class)
internal fun ByteArray.toHex(): String = toHexString()

/** Decodes lowercase or uppercase hex; throws [IllegalArgumentException] on anything else. */
@OptIn(ExperimentalStdlibApi::class)
internal fun String.hexToBytes(): ByteArray = hexToByteArray()

internal fun String.utf8(): ByteArray = encodeToByteArray()
