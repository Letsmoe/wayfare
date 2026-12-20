package dev.letsmoe.wayfare.simulator

import dev.letsmoe.wayfare.engine.GameDefinition
import dev.letsmoe.wayfare.engine.GameFold
import dev.letsmoe.wayfare.engine.GeoPoint
import dev.letsmoe.wayfare.engine.Hlc
import dev.letsmoe.wayfare.engine.HybridClock
import dev.letsmoe.wayfare.engine.LogEvent
import dev.letsmoe.wayfare.engine.Rules
import dev.letsmoe.wayfare.engine.Scope
import dev.letsmoe.wayfare.engine.Sha256
import dev.letsmoe.wayfare.engine.Value
import dev.letsmoe.wayfare.engine.ValueCodec
import dev.letsmoe.wayfare.engine.tableOf
import dev.letsmoe.wayfare.engine.text
import dev.letsmoe.wayfare.engine.toHex
import dev.letsmoe.wayfare.lua.LuaScriptHost

/**
 * One player's phone: their identity, their clock, and the game as their phone sees it.
 *
 * It holds the same engine the app runs, minus transport and storage. Events it creates are
 * applied locally at once, as on a real phone, and handed to the caller to deliver.
 *
 * @param clockOffset How far this phone's clock is off, in milliseconds.
 */
class Device(
    val player: String,
    private val definition: GameDefinition,
    private val gameSeed: String,
    teamSecrets: Map<String, ByteArray>,
    private val clockOffset: Long = 0,
) : AutoCloseable {
    private var secrets = teamSecrets
    private val clock = HybridClock { trueNow + clockOffset }
    private val seqByScope = mutableMapOf<Scope, Long>()

    /** The simulated true time; the simulation advances it. */
    var trueNow: Long = 0

    var fold: GameFold = newFold()
        private set

    /** Events this phone created, in order; persisted on a real phone. */
    val ownEvents = mutableListOf<LogEvent>()

    /** Receives events from elsewhere (duplicates are harmless). */
    fun receive(events: Collection<LogEvent>) {
        events.forEach { clock.observe(it.hlc) }
        fold.insert(events)
    }

    /** Creates an event as this player, applies it locally and returns it for delivery. */
    fun create(
        type: String,
        body: Value = Value.Empty,
        scope: Scope = Scope.Game,
        location: GeoPoint? = null,
    ): LogEvent {
        val seq = (seqByScope[scope] ?: 0) + 1
        seqByScope[scope] = seq
        val event = eventOf(player, scope, seq, clock.next(), type, body, location)
        ownEvents += event
        fold.insert(listOf(event))
        return event
    }

    /** A public game action, such as `ask` or `answer`. */
    fun act(
        name: String,
        args: Value = Value.Empty,
        location: GeoPoint? = null,
    ): LogEvent = create("action", tableOf("name" to name, "args" to args), Scope.Game, location)

    /** A team-private action, such as `keep`. */
    fun teamAct(
        team: String,
        name: String,
        args: Value = Value.Empty,
    ): LogEvent = create("action", tableOf("name" to name, "args" to args), Scope.Team(team))

    fun view(): Value.Table = fold.view(player, trueNow + clockOffset) as Value.Table

    fun automate(location: GeoPoint?): List<Value> {
        val device = tableOf("location" to location?.let { tableOf("lat" to it.latE6, "lon" to it.lonE6) })
        val actions = fold.automate(player, trueNow + clockOffset, device) as Value.Table
        return actions.items
    }

    /** Fires due timers on the live state, as the app does on a clock tick. */
    fun tick() {
        fold.advanceTo(trueNow + clockOffset)
    }

    /** A team secret arrived (a key grant); the private state is rebuilt from the log. */
    fun learnTeamSecret(
        team: String,
        secret: ByteArray,
    ) {
        secrets = secrets + (team to secret)
        val events = fold.events.toList()
        fold.close()
        fold = newFold()
        fold.insert(events)
    }

    fun teamOf(): String? = (view()["players"] as? Value.Table)?.get(player)?.let { (it as? Value.Table)?.get("team")?.text }

    override fun close() {
        fold.close()
    }

    private fun newFold(): GameFold =
        GameFold({
            Rules(
                host = LuaScriptHost(),
                definition = definition,
                me = player,
                gameSeed = gameSeed,
                teamSecrets = secrets,
            )
        })

    companion object {
        /** An event with a content-derived id, like the real transport computes. */
        fun eventOf(
            author: String,
            scope: Scope,
            seq: Long,
            hlc: Hlc,
            type: String,
            body: Value,
            location: GeoPoint?,
        ): LogEvent {
            val content =
                tableOf(
                    "author" to author,
                    "scope" to scope.toString(),
                    "seq" to seq,
                    "hlc" to listOf(hlc.millis, hlc.counter.toLong()),
                    "type" to type,
                    "body" to body,
                    "loc" to location?.toValue(),
                )
            val id = Sha256.digest(ValueCodec.encode(content)).toHex()
            return LogEvent(id, author, scope, seq, hlc, type, body, location)
        }
    }
}
