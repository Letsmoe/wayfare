package dev.letsmoe.wayfare.simulator

import dev.letsmoe.wayfare.engine.GameDefinition
import dev.letsmoe.wayfare.engine.LogEvent
import dev.letsmoe.wayfare.engine.Scope
import dev.letsmoe.wayfare.engine.Value
import dev.letsmoe.wayfare.engine.table
import dev.letsmoe.wayfare.engine.tableOf
import dev.letsmoe.wayfare.engine.text
import kotlin.random.Random

/**
 * Several phones playing one game over an unreliable relay, in simulated time.
 *
 * The relay loses publishes (the phone retries from its outbox), loses and reorders deliveries
 * (phones catch up with a periodic full fetch), and duplicates events. Phones go offline for a
 * while, keep playing alone, and come back. Their clocks are skewed. Players are [RandomBot]s.
 *
 * Everything is driven by one seeded [Random], so a failing seed replays exactly.
 */
class Simulation(
    private val definition: GameDefinition,
    private val teams: List<Pair<String, String>>,
    private val players: Map<String, String>,
    private val faults: Faults,
    seed: Long,
    startTime: Long = 1_700_000_000_000,
) : AutoCloseable {
    /** How hostile the network and the players are. */
    data class Faults(
        val publishLoss: Double = 0.3,
        val deliveryLoss: Double = 0.3,
        val duplicateChance: Double = 0.1,
        val maxClockSkewMs: Long = 20_000,
        val offlineChance: Double = 0.05,
        val maxOfflineSteps: Int = 15,
        val fullFetchEvery: Int = 6,
        val actChance: Double = 0.5,
        val maxStepMs: Long = 120_000,
    )

    private val random = Random(seed)
    private val bot = RandomBot(random, BERLIN_CENTRE)
    private val relay = mutableListOf<LogEvent>()
    private val outbox = players.keys.associateWith { ArrayDeque<LogEvent>() }
    private val offlineSteps = players.keys.associateWith { 0 }.toMutableMap()
    private val teamSecrets = teams.associate { (id, _) -> id to "secret-of-$id".encodeToByteArray() }
    private var step = 0

    var now: Long = startTime
        private set

    val devices: Map<String, Device> =
        players.mapValues { (player, team) ->
            val skew = random.nextLong(-faults.maxClockSkewMs, faults.maxClockSkewMs + 1)
            Device(player, definition, GAME_SEED, mapOf(team to teamSecrets.getValue(team)), skew).also {
                it.trueNow = startTime
            }
        }

    private val creator = players.keys.first()

    init {
        val body = definition.toValue() + tableOf("teams" to teams.map { (id, name) -> mapOf("id" to id, "name" to name) })
        send(creator, devices.getValue(creator).create(GameDefinition.GENESIS_TYPE, body))
    }

    /** Runs [steps] rounds of time passing, network activity and players acting. */
    fun run(steps: Int) {
        repeat(steps) { runStep() }
    }

    /** Ends all faults: every phone comes online, publishes everything and fetches everything. */
    fun heal() {
        offlineSteps.keys.forEach { offlineSteps[it] = 0 }
        repeat(3) {
            players.keys.forEach { player ->
                relay += outbox.getValue(player)
                outbox.getValue(player).clear()
            }
            players.keys.forEach { deliver(it, relay.toList()) }
        }
    }

    /** The public state hash of every phone, after all phones advance to the same time. */
    fun publicHashes(at: Long = now + 24 * 3_600_000L): Map<String, String> =
        devices.mapValues { (_, device) ->
            device.fold.advanceTo(at)
            device.fold.publicStateHash()
        }

    /** Every event the relay holds, without duplicates. */
    fun relayEvents(): List<LogEvent> = relay.distinctBy { it.id }

    fun teamOf(player: String): String = players.getValue(player)

    override fun close() {
        devices.values.forEach { it.close() }
    }

    private fun runStep() {
        step++
        now += random.nextLong(1_000, faults.maxStepMs)
        for ((player, device) in devices) {
            device.trueNow = now
            updateConnectivity(player)
            val online = offlineSteps.getValue(player) == 0
            if (online) {
                publishOutbox(player)
                receive(player)
            }
            device.tick()
            act(player, device)
        }
    }

    private fun updateConnectivity(player: String) {
        val remaining = offlineSteps.getValue(player)
        offlineSteps[player] =
            when {
                remaining > 0 -> remaining - 1
                random.nextDouble() < faults.offlineChance -> random.nextInt(1, faults.maxOfflineSteps + 1)
                else -> 0
            }
    }

    private fun publishOutbox(player: String) {
        val queue = outbox.getValue(player)
        val kept = ArrayDeque<LogEvent>()
        for (event in queue) {
            if (random.nextDouble() < faults.publishLoss) {
                kept += event
            } else {
                relay += event
                if (random.nextDouble() < faults.duplicateChance) relay += event
            }
        }
        queue.clear()
        queue += kept
    }

    private fun receive(player: String) {
        val fullFetch = step % faults.fullFetchEvery == 0
        val batch = relay.filter { fullFetch || random.nextDouble() >= faults.deliveryLoss }.shuffled(random)
        deliver(player, batch)
    }

    private fun deliver(
        player: String,
        events: List<LogEvent>,
    ) {
        val team = players.getValue(player)
        val visible =
            events.filter { event ->
                when (val scope = event.scope) {
                    Scope.Game -> true
                    is Scope.Team -> scope.teamId == team
                }
            }
        devices.getValue(player).receive(visible)
    }

    private fun send(
        player: String,
        event: LogEvent,
    ) {
        outbox.getValue(player) += event
    }

    private fun act(
        player: String,
        device: Device,
    ) {
        val view = device.view()
        when (view["phase"].text) {
            "new", "lobby" -> actInLobby(player, device, view)
            "running" -> actInGame(player, device, view)
        }
    }

    private fun actInLobby(
        player: String,
        device: Device,
        view: Value.Table,
    ) {
        if (view["phase"].text != "lobby") return
        val record = view["players"].table?.get(player)?.table
        when {
            record == null -> send(player, device.create("join", tableOf("name" to player)))
            record["team"].text == null -> send(player, device.create("pick_team", tableOf("team" to players.getValue(player))))
            player == creator && everyoneReady(view) && random.nextInt(3) == 0 -> send(player, device.create("start"))
        }
    }

    private fun everyoneReady(view: Value.Table): Boolean {
        val joined = view["players"].table?.fields.orEmpty()
        return players.keys.all { joined[it]?.table?.get("team")?.text != null }
    }

    private fun actInGame(
        player: String,
        device: Device,
        view: Value.Table,
    ) {
        val here = bot.randomLocation()
        device.automate(here).forEach { action ->
            val table = action as Value.Table
            send(player, device.act(table["action"].text.orEmpty(), table["args"]))
        }
        if (random.nextDouble() >= faults.actChance) return
        val choice = bot.choices(view).randomOrNull(random) ?: return
        val event =
            if (choice.team) {
                device.teamAct(players.getValue(player), choice.action, choice.args)
            } else {
                device.act(choice.action, choice.args, if (choice.needsLocation || random.nextBoolean()) here else null)
            }
        send(player, event)
    }

    companion object {
        val BERLIN_CENTRE = RandomBot.Area(minLat = 52_480_000, maxLat = 52_560_000, minLon = 13_330_000, maxLon = 13_480_000)
    }
}
