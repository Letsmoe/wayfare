package dev.letsmoe.wayfare.engine

/**
 * A hybrid logical clock stamp: wall-clock milliseconds, plus a counter that orders stamps
 * within the same millisecond. See [HybridClock].
 */
public data class Hlc(
    val millis: Long,
    val counter: Int,
) : Comparable<Hlc> {
    override fun compareTo(other: Hlc): Int = compareValuesBy(this, other, Hlc::millis, Hlc::counter)
}

/** Which log an event belongs to: the game log everyone reads, or one team's private log. */
public sealed interface Scope {
    public data object Game : Scope

    public data class Team(
        val teamId: String,
    ) : Scope

    public companion object {
        public fun parse(text: String): Scope =
            if (text == "game") {
                Game
            } else {
                require(text.startsWith("team:")) { "unknown scope '$text'" }
                Team(text.removePrefix("team:"))
            }
    }
}

/** The text form used in event bodies and the Lua rules: `game` or `team:<id>`. */
public val Scope.text: String
    get() =
        when (this) {
            Scope.Game -> "game"
            is Scope.Team -> "team:$teamId"
        }

/** A position in integer microdegrees, so it can enter game state (which has no floats). */
public data class GeoPoint(
    val latE6: Long,
    val lonE6: Long,
    val accuracyMeters: Long = 0,
) {
    public fun toValue(): Value = tableOf("lat" to latE6, "lon" to lonE6, "acc" to accuracyMeters)

    public companion object {
        public fun fromDegrees(
            latitude: Double,
            longitude: Double,
            accuracyMeters: Double = 0.0,
        ): GeoPoint =
            GeoPoint(
                latE6 = kotlin.math.round(latitude * 1e6).toLong(),
                lonE6 = kotlin.math.round(longitude * 1e6).toLong(),
                accuracyMeters = kotlin.math.round(accuracyMeters).toLong(),
            )
    }
}

/**
 * One entry of a game's log: an action by one player, already authenticated by the transport.
 *
 * Events are immutable and identified by [id], a hash over their signed content. [seq] counts
 * this author's events in this [scope] from 1 without gaps, which is how missing events are
 * noticed (see [SeqTracker]).
 */
public data class LogEvent(
    val id: String,
    val author: String,
    val scope: Scope,
    val seq: Long,
    val hlc: Hlc,
    val type: String,
    val body: Value = Value.Empty,
    val location: GeoPoint? = null,
) {
    /** The total order every device agrees on: clock stamp, then author, then id. */
    public val orderKey: OrderKey get() = OrderKey(hlc, author, id)

    /** The event as the Lua rules see it. */
    public fun toValue(): Value.Table =
        tableOf(
            "id" to id,
            "author" to author,
            "scope" to scope.text,
            "seq" to seq,
            "time" to hlc.millis,
            "type" to type,
            "body" to body,
            "loc" to location?.toValue(),
        )
}

/** Sort key of [LogEvent]; see [LogEvent.orderKey]. */
public data class OrderKey(
    val hlc: Hlc,
    val author: String,
    val id: String,
) : Comparable<OrderKey> {
    override fun compareTo(other: OrderKey): Int =
        compareValuesBy(this, other, OrderKey::hlc, OrderKey::author, OrderKey::id)
}
