package dev.letsmoe.wayfare.simulator

import dev.letsmoe.wayfare.engine.GameDefinition
import dev.letsmoe.wayfare.engine.GeoPoint
import dev.letsmoe.wayfare.engine.LogEvent
import dev.letsmoe.wayfare.engine.Scope
import dev.letsmoe.wayfare.engine.StepResult
import dev.letsmoe.wayfare.engine.Value
import dev.letsmoe.wayfare.engine.tableOf

/**
 * A game around one table: every phone online and every event delivered at once, in order.
 * The simplest setting for writing a game's scenario tests; [Simulation] adds the faults.
 *
 * Players are given as name to team id; the first player creates the game.
 */
class Table(
    definition: GameDefinition,
    teams: List<Pair<String, String>>,
    players: Map<String, String>,
    startTime: Long = 1_700_000_000_000,
) : AutoCloseable {
    private val playerTeams = players
    private val teamSecrets = teams.associate { (id, _) -> id to "secret-of-$id".encodeToByteArray() }

    val devices: Map<String, Device> =
        players.mapValues { (player, team) ->
            Device(player, definition, GAME_SEED, mapOf(team to teamSecrets.getValue(team))).also {
                it.trueNow = startTime
            }
        }

    var now: Long = startTime
        private set

    init {
        val genesisBody = definition.toValue() + tableOf("teams" to teams.map { (id, name) -> mapOf("id" to id, "name" to name) })
        deliver(device(players.keys.first()).create(GameDefinition.GENESIS_TYPE, genesisBody))
        players.forEach { (player, team) ->
            deliver(device(player).create("join", tableOf("name" to player)))
            deliver(device(player).create("pick_team", tableOf("team" to team)))
        }
    }

    fun device(player: String): Device = devices.getValue(player)

    /** Moves time forward and fires due timers on every phone. */
    fun advance(millis: Long) {
        now += millis
        devices.values.forEach {
            it.trueNow = now
            it.tick()
        }
    }

    fun start(by: String = devices.keys.first()): StepResult = deliverAndCheck(device(by).create("start"))

    fun act(
        player: String,
        name: String,
        args: Map<String, Any?> = emptyMap(),
        at: GeoPoint? = null,
    ): StepResult =
        deliverAndCheck(
            device(player).act(
                name,
                dev.letsmoe.wayfare.engine
                    .valueOf(args),
                at,
            ),
        )

    fun teamAct(
        player: String,
        name: String,
        args: Map<String, Any?> = emptyMap(),
    ): StepResult =
        deliverAndCheck(
            device(player).teamAct(
                playerTeams.getValue(player),
                name,
                dev.letsmoe.wayfare.engine
                    .valueOf(args),
            ),
        )

    /** Runs a phone's automatic actions (auto-answers) as if it were standing at [at]. */
    fun automate(
        player: String,
        at: GeoPoint?,
    ): List<StepResult> =
        device(player).automate(at).map { action ->
            val table = action as Value.Table
            // Like the app: the position goes along only when the action asks for it.
            val location = at.takeIf { table["needs_location"] == Value.Bool(true) }
            deliverAndCheck(device(player).act((table["action"] as Value.Text).value, table["args"], location))
        }

    fun view(player: String): Value.Table = device(player).view()

    fun publicHashes(): Set<String> = devices.values.map { it.fold.publicStateHash() }.toSet()

    override fun close() {
        devices.values.forEach { it.close() }
    }

    private fun deliverAndCheck(event: LogEvent): StepResult {
        deliver(event)
        return device(event.author).fold.outcomes.getValue(event.id)
    }

    private fun deliver(event: LogEvent) {
        devices.forEach { (player, device) ->
            val sees =
                when (val scope = event.scope) {
                    Scope.Game -> true
                    is Scope.Team -> playerTeams[player] == scope.teamId
                }
            if (sees && player != event.author) device.receive(listOf(event))
        }
    }
}

/** The public randomness seed of simulated games; the app uses the game id. */
const val GAME_SEED = "simulated-game"

/** A table with the fields of both; fields of [other] win. */
operator fun Value.Table.plus(other: Value.Table): Value.Table = Value.Table(items, fields + other.fields)
