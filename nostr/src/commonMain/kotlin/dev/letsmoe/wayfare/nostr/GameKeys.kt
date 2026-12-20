package dev.letsmoe.wayfare.nostr

private const val SECRET_SIZE = 32
private const val GAME_ID_SIZE = 16
private val GAME_SALT = "wayfare/v1/game".utf8()
private val TEAM_SALT = "wayfare/v1/team".utf8()

/**
 * Everything derived from a game's shared secret (the one carried in the invite).
 *
 * Each purpose gets its own HKDF-SHA256 output, so learning one (say the tag key) reveals nothing
 * about another.
 */
public class GameKeys private constructor(
    /** A stable public name for the game, safe to show and to use as a storage key. Never sent to relays. */
    public val gameId: String,
    /** The NIP-44 conversation key (`k_enc` run through HKDF-extract) the envelope is encrypted with. */
    internal val encryptionKey: ByteArray,
    /** The HMAC key behind the hourly `h` tags (`k_tag`). */
    internal val tagKey: ByteArray,
) {
    override fun toString(): String = "GameKeys(gameId=$gameId)"

    public companion object {
        /** Derives the game keys from the 32-byte [gameSecret]. */
        public fun fromSecret(gameSecret: ByteArray): GameKeys {
            require(gameSecret.size == SECRET_SIZE) { "game secret must be 32 bytes" }
            val prk = hkdfExtract(gameSecret, GAME_SALT)
            val encryptionSecret = hkdfExpand(prk, "enc".utf8(), SECRET_SIZE)
            return GameKeys(
                gameId = hkdfExpand(prk, "id".utf8(), GAME_ID_SIZE).toHex(),
                encryptionKey = Nip44.conversationKeyFromSecret(encryptionSecret),
                tagKey = hkdfExpand(prk, "tag".utf8(), SECRET_SIZE),
            )
        }
    }
}

/** The key a team's private log is encrypted with, derived from the team's secret (`k_team`). */
public class TeamKeys private constructor(
    /** The NIP-44 conversation key for team-scoped events. */
    internal val encryptionKey: ByteArray,
) {
    override fun toString(): String = "TeamKeys"

    public companion object {
        /** Derives the team key from the 32-byte [teamSecret]. */
        public fun fromSecret(teamSecret: ByteArray): TeamKeys {
            require(teamSecret.size == SECRET_SIZE) { "team secret must be 32 bytes" }
            val prk = hkdfExtract(teamSecret, TEAM_SALT)
            return TeamKeys(Nip44.conversationKeyFromSecret(hkdfExpand(prk, "enc".utf8(), SECRET_SIZE)))
        }
    }
}
