package dev.letsmoe.wayfare.nostr

import kotlin.io.encoding.Base64

/** Thrown by [Invite.decode] when the text is not a valid invite. */
public class InviteFormatException(
    message: String,
) : Exception(message)

private const val VERSION = 1
private const val TYPE_VERSION = 0x00
private const val TYPE_GAME_SECRET = 0x02
private const val TYPE_RELAY = 0x04
private const val TYPE_EXPIRY = 0x05
private const val SECRET_SIZE = 32
private const val CHECKSUM_SIZE = 4
private const val EXPIRY_SIZE = 8
private const val MAX_VALUE_SIZE = 255
private const val NATIVE_PREFIX = "wayfare://join"
private val urlSafeNoPadding = Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT)

/**
 * What a player needs to join a game: the shared secret, the relays to meet on and an optional
 * expiry after which the invite should be refused.
 *
 * The wire form is a base64url TLV blob with a 4-byte checksum, small enough for a QR code. The
 * blob lives in the URL fragment so web servers never see the secret.
 */
public class Invite(
    gameSecret: ByteArray,
    public val relays: List<String>,
    /** Epoch seconds after which the invite is no longer valid, or null for no expiry. */
    public val expiresAt: Long? = null,
) {
    /** The 32-byte game secret. Returns a copy. */
    public val gameSecret: ByteArray = gameSecret.copyOf()
        get() = field.copyOf()

    init {
        require(gameSecret.size == SECRET_SIZE) { "game secret must be 32 bytes" }
        require(relays.all { it.isRelayUrl() && it.utf8().size <= MAX_VALUE_SIZE }) { "invalid relay URL" }
    }

    /** True when the invite has an expiry that is before [nowEpochSeconds]. */
    public fun isExpired(nowEpochSeconds: Long): Boolean = expiresAt != null && nowEpochSeconds > expiresAt

    /** The blob alone: base64url without padding. */
    public fun toBlob(): String = urlSafeNoPadding.encode(withChecksum(tlvBytes()))

    /** The app link: `wayfare://join#<blob>`. */
    public fun encode(): String = "$NATIVE_PREFIX#${toBlob()}"

    /** The shareable web link `<base>/j#<blob>`; [base] is the site root, with or without a trailing slash. */
    public fun toWebLink(base: String): String = "${base.trimEnd('/')}/j#${toBlob()}"

    override fun equals(other: Any?): Boolean =
        other is Invite && gameSecret.contentEquals(other.gameSecret) && relays == other.relays &&
            expiresAt == other.expiresAt

    override fun hashCode(): Int = (gameSecret.contentHashCode() * 31 + relays.hashCode()) * 31 + expiresAt.hashCode()

    // The secret stays out of logs.
    override fun toString(): String = "Invite(relays=$relays, expiresAt=$expiresAt)"

    private fun tlvBytes(): ByteArray {
        val out = ArrayList<Byte>()

        fun field(
            type: Int,
            value: ByteArray,
        ) {
            out.add(type.toByte())
            out.add(value.size.toByte())
            value.forEach { out.add(it) }
        }
        field(TYPE_VERSION, byteArrayOf(VERSION.toByte()))
        field(TYPE_GAME_SECRET, gameSecret)
        relays.forEach { field(TYPE_RELAY, it.utf8()) }
        expiresAt?.let { field(TYPE_EXPIRY, it.toBigEndian()) }
        return out.toByteArray()
    }

    public companion object {
        /**
         * Parses any of the three forms: `wayfare://join#<blob>`, a web link `<base>/j#<blob>`, or the
         * bare blob. Throws [InviteFormatException] for a wrong checksum, version or shape.
         */
        public fun decode(text: String): Invite = parseFields(checkedBody(text))

        /** Like [decode], but null instead of an exception. */
        public fun decodeOrNull(text: String): Invite? = runCatching { decode(text) }.getOrNull()

        /** The blob after the `#` (or the whole text), decoded, with the checksum verified and removed. */
        private fun checkedBody(text: String): ByteArray {
            val trimmed = text.trim()
            val blob = if ('#' in trimmed) trimmed.substringAfterLast('#') else trimmed
            val bytes = urlSafeNoPadding.decodeOrNull(blob) ?: throw InviteFormatException("not a valid invite code")
            val body = bytes.copyOfRange(0, maxOf(0, bytes.size - CHECKSUM_SIZE))
            val checksum = bytes.copyOfRange(body.size, bytes.size)
            if (body.isEmpty() || !checksum.contentEquals(checksumOf(body))) {
                throw InviteFormatException("invite checksum does not match")
            }
            return body
        }

        private fun parseFields(body: ByteArray): Invite {
            val fields = readFields(body)
            val relays = fields.filter { it.first == TYPE_RELAY }.map { it.second.decodeToString() }
            val secret = fields.firstOrNull { it.first == TYPE_GAME_SECRET }?.second
            val version =
                fields
                    .firstOrNull { it.first == TYPE_VERSION }
                    ?.second
                    ?.singleOrNull()
                    ?.toInt()
            val expiry = fields.firstOrNull { it.first == TYPE_EXPIRY }?.second
            if (secret == null || !isSupported(version, secret, expiry, relays)) {
                throw InviteFormatException("not a Wayfare invite this version understands")
            }
            return Invite(secret, relays, expiry?.toLongBigEndian())
        }

        private fun isSupported(
            version: Int?,
            secret: ByteArray,
            expiry: ByteArray?,
            relays: List<String>,
        ): Boolean =
            version == VERSION && secret.size == SECRET_SIZE && (expiry == null || expiry.size == EXPIRY_SIZE) &&
                relays.all { it.isRelayUrl() }

        /** The TLV fields in order as (type, value). Unknown types are returned too and simply never looked at. */
        private fun readFields(body: ByteArray): List<Pair<Int, ByteArray>> {
            val fields = ArrayList<Pair<Int, ByteArray>>()
            var offset = 0
            while (offset < body.size) {
                val length = if (offset + 1 < body.size) body[offset + 1].toInt() and 0xFF else -1
                if (length < 0 || offset + 2 + length > body.size) throw InviteFormatException("truncated field")
                fields.add((body[offset].toInt() and 0xFF) to body.copyOfRange(offset + 2, offset + 2 + length))
                offset += 2 + length
            }
            return fields
        }
    }
}

private fun withChecksum(body: ByteArray): ByteArray = body + checksumOf(body)

private fun checksumOf(body: ByteArray): ByteArray = sha256Of(body).copyOfRange(0, CHECKSUM_SIZE)

private fun String.isRelayUrl(): Boolean = startsWith("wss://") || startsWith("ws://")

private fun Long.toBigEndian(): ByteArray = ByteArray(EXPIRY_SIZE) { (this ushr (8 * (EXPIRY_SIZE - 1 - it))).toByte() }

private fun ByteArray.toLongBigEndian(): Long = fold(0L) { acc, b -> (acc shl 8) or (b.toLong() and 0xFF) }

private fun Base64.decodeOrNull(text: String): ByteArray? = runCatching { decode(text) }.getOrNull()
