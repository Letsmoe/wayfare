package dev.letsmoe.wayfare.session.sync

import dev.letsmoe.wayfare.nostr.KeyPair
import dev.letsmoe.wayfare.nostr.NostrEvent
import dev.letsmoe.wayfare.nostr.WAYFARE_KIND
import kotlin.io.encoding.Base64

/**
 * Splits signed events that are too big for relays into compressed chunks, and puts them back
 * together. Only the game's first event usually needs this: it carries the game's Lua sources and
 * its map data. Relays commonly refuse events over 64 KB, and NIP-44 encrypts at most 64 KB.
 *
 * A chunk is itself a small signed event: `["t", "chunk"] ["m", <id of the whole>] ["i", i] ["n", n]`
 * with a slice of the Base64 of the deflated JSON of the whole event as its content.
 */
internal object Chunks {
    /** Events whose JSON is longer than this are split. */
    const val MAX_WHOLE_JSON = 30_000

    /** Characters of Base64 per chunk; small enough to stay far below relay limits once sealed. */
    private const val PART_LENGTH = 20_000

    fun needsSplitting(event: NostrEvent): Boolean = event.toJson().length > MAX_WHOLE_JSON

    fun split(
        identity: KeyPair,
        gameId: String,
        whole: NostrEvent,
    ): List<NostrEvent> {
        val packed = Base64.encode(deflate(whole.toJson().encodeToByteArray()))
        val parts = packed.chunked(PART_LENGTH)
        return parts.mapIndexed { index, part ->
            NostrEvent.sign(
                identity,
                createdAt = whole.createdAt,
                kind = WAYFARE_KIND,
                tags =
                    listOf(
                        listOf("g", gameId),
                        listOf("t", InnerEvents.TYPE_CHUNK),
                        listOf("m", whole.id),
                        listOf("i", index.toString()),
                        listOf("n", parts.size.toString()),
                    ),
                content = part,
            )
        }
    }

    /** Collects chunks until a whole event is complete. Not thread-safe. */
    class Assembler {
        private val pending = mutableMapOf<String, MutableMap<Int, String>>()

        /** Adds a chunk; returns the whole event once every chunk arrived and it verifies. */
        fun add(chunk: NostrEvent): NostrEvent? {
            val wholeId = chunk.tagValues("m").firstOrNull()
            val index = chunk.tagValues("i").firstOrNull()?.toIntOrNull()
            val count = chunk.tagValues("n").firstOrNull()?.toIntOrNull()
            if (wholeId == null || index == null || count == null) return null
            val parts = pending.getOrPut(wholeId) { mutableMapOf() }
            parts[index] = chunk.content
            if (parts.size < count) return null
            pending.remove(wholeId)
            val whole =
                runCatching {
                    val json = inflate(Base64.decode((0 until count).joinToString("") { parts.getValue(it) })).decodeToString()
                    NostrEvent.fromJson(json)
                }.getOrNull()
            return whole?.takeIf { it.id == wholeId && it.verify() }
        }
    }
}

/** zlib deflate of [data]; platform code, because Kotlin's common library has no compression. */
internal expect fun deflate(data: ByteArray): ByteArray

/** The inverse of [deflate]. */
internal expect fun inflate(data: ByteArray): ByteArray
