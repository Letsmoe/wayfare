package dev.letsmoe.wayfare.session.sync

import dev.letsmoe.wayfare.engine.GeoPoint
import dev.letsmoe.wayfare.engine.Hlc
import dev.letsmoe.wayfare.engine.LogEvent
import dev.letsmoe.wayfare.engine.Scope
import dev.letsmoe.wayfare.engine.Value
import dev.letsmoe.wayfare.engine.ValueCodec
import dev.letsmoe.wayfare.engine.text
import dev.letsmoe.wayfare.nostr.KeyPair
import dev.letsmoe.wayfare.nostr.NostrEvent
import dev.letsmoe.wayfare.nostr.WAYFARE_KIND
import kotlin.io.encoding.Base64

/**
 * The signed form of a game event: a Nostr event signed with the player's identity key, which the
 * transport then seals for the relays (see `Envelope`). Its id is the engine's event id.
 *
 * Tags carry what the engine orders and checks by; the content is the body in the engine's
 * canonical encoding. The game id is signed in, so an event cannot be replayed into another game.
 *
 * ```
 * ["g", gameId] ["s", "game" | "team:<id>"] ["q", seq] ["c", hlcMillis, hlcCounter] ["t", type]
 * ["l", latE6, lonE6, accuracy]   optional
 * ```
 */
internal object InnerEvents {
    const val TYPE_PRESENCE = "presence"
    const val TYPE_CHUNK = "chunk"
    const val TYPE_TEAM_KEY_GRANT = "team_key_grant"

    fun sign(
        identity: KeyPair,
        gameId: String,
        scope: Scope,
        seq: Long,
        hlc: Hlc,
        type: String,
        body: Value,
        location: GeoPoint? = null,
    ): NostrEvent {
        val tags =
            buildList {
                add(listOf("g", gameId))
                add(listOf("s", scope.text))
                add(listOf("q", seq.toString()))
                add(listOf("c", hlc.millis.toString(), hlc.counter.toString()))
                add(listOf("t", type))
                if (location != null) {
                    add(listOf("l", location.latE6.toString(), location.lonE6.toString(), location.accuracyMeters.toString()))
                }
            }
        return NostrEvent.sign(
            identity,
            createdAt = hlc.millis / MILLIS_PER_SECOND,
            kind = WAYFARE_KIND,
            tags = tags,
            content = Base64.encode(ValueCodec.encode(body)),
        )
    }

    /** The event's type tag, or null if it has none. */
    fun typeOf(inner: NostrEvent): String? = inner.tagValues("t").firstOrNull()

    /** The engine's view of a signed event, or null if it is malformed or belongs to another game. */
    fun toLogEvent(
        inner: NostrEvent,
        gameId: String,
    ): LogEvent? =
        runCatching {
            if (inner.tagValues("g").firstOrNull() != gameId) return null
            val clock = inner.tags.first { it.size >= 3 && it[0] == "c" }
            val location =
                inner.tags.firstOrNull { it.size >= 4 && it[0] == "l" }?.let {
                    GeoPoint(it[1].toLong(), it[2].toLong(), it[3].toLong())
                }
            LogEvent(
                id = inner.id,
                author = inner.pubkey,
                scope = Scope.parse(inner.tagValues("s").first()),
                seq = inner.tagValues("q").first().toLong(),
                hlc = Hlc(clock[1].toLong(), clock[2].toInt()),
                type = typeOf(inner) ?: return null,
                body = ValueCodec.decode(Base64.decode(inner.content)),
                location = location,
            )
        }.getOrNull()

    /** A presence message: a live position and sync status, never part of the log. */
    fun presence(
        identity: KeyPair,
        gameId: String,
        scope: Scope,
        nowMillis: Long,
        body: Value,
    ): NostrEvent =
        NostrEvent.sign(
            identity,
            createdAt = nowMillis / MILLIS_PER_SECOND,
            kind = WAYFARE_KIND,
            tags = listOf(listOf("g", gameId), listOf("s", scope.text), listOf("t", TYPE_PRESENCE)),
            content = Base64.encode(ValueCodec.encode(body)),
        )

    fun presenceBody(
        inner: NostrEvent,
        gameId: String,
    ): Value.Table? =
        runCatching {
            if (inner.tagValues("g").firstOrNull() != gameId) return null
            ValueCodec.decode(Base64.decode(inner.content)) as? Value.Table
        }.getOrNull()

    /** The scope tag of a presence message. */
    fun scopeOf(inner: NostrEvent): Scope? = inner.tagValues("s").firstOrNull()?.let { runCatching { Scope.parse(it) }.getOrNull() }

    private const val MILLIS_PER_SECOND = 1000L
}

/** The text of a field of a table, or null. */
internal fun Value.Table.string(name: String): String? = this[name].text
