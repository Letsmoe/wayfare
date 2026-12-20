package dev.letsmoe.wayfare.nostr

/** Seconds in one tag window. Events carry the tag of the window they were published in. */
public const val WINDOW_SECONDS: Long = 3600

/** The one-hour window that [epochSeconds] falls in. */
public fun windowIndex(epochSeconds: Long): Long = epochSeconds / WINDOW_SECONDS

/**
 * The `h` tag value for window [index] of [game]: `hex(HMAC-SHA256(k_tag, "w" + index))`.
 *
 * Without the game's key, tags from different hours cannot be linked to each other or to a game.
 */
public fun windowTag(
    game: GameKeys,
    index: Long,
): String = hmacSha256(game.tagKey, "w$index".utf8()).toHex()
