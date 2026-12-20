package dev.letsmoe.wayfare.simulator

import dev.letsmoe.wayfare.engine.GameDefinition
import dev.letsmoe.wayfare.engine.GameFold
import dev.letsmoe.wayfare.engine.LogEvent
import dev.letsmoe.wayfare.engine.Rules
import dev.letsmoe.wayfare.engine.Scope
import dev.letsmoe.wayfare.engine.Value
import dev.letsmoe.wayfare.engine.table
import dev.letsmoe.wayfare.engine.text
import dev.letsmoe.wayfare.lua.LuaScriptHost
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The engine's promise for one game: random bots play it over a faulty network, and afterwards
 * every phone holds the same public state. Subclasses supply the game and say what "the bots
 * actually got somewhere" means for it. A failure prints its seed so it can be replayed.
 */
abstract class GameConvergenceSuite(
    private val definition: GameDefinition,
    /** The action the bots must try at least once for the game to count as played. */
    private val keyAction: String,
    /** Whether a phone's view shows the game has progressed past the first moves. */
    private val progressed: (Value.Table) -> Boolean,
) {
    private val runs = System.getProperty("wayfare.simRuns")?.toInt() ?: 10
    private val teams = listOf("red" to "Red", "blue" to "Blue", "green" to "Green")
    private val players = mapOf("ana" to "red", "ben" to "red", "cem" to "blue", "dia" to "blue", "eli" to "green")

    private fun simulate(
        seed: Long,
        faults: Simulation.Faults = Simulation.Faults(),
        steps: Int = 120,
        check: (Simulation) -> Unit,
    ) {
        Simulation(definition, teams, players, faults, seed).use { simulation ->
            try {
                simulation.run(steps)
                simulation.heal()
                check(simulation)
            } catch (failure: Throwable) {
                throw AssertionError("simulation seed $seed failed: ${failure.message}", failure)
            }
        }
    }

    private fun seeds(): List<Long> = (1..runs).map { Random(it * 104_729L).nextLong() }

    @Test
    fun `every phone ends with the same public state, whatever the network did`() {
        seeds().forEach { seed ->
            simulate(seed) { simulation ->
                val hashes = simulation.publicHashes()
                assertEquals(1, hashes.values.toSet().size, "public state differs between phones: $hashes")
            }
        }
    }

    @Test
    fun `the public state equals a fold of all events received at once`() {
        seeds().forEach { seed ->
            simulate(seed) { simulation ->
                val at = simulation.now + DAY
                val reference = referenceHash(simulation.relayEvents(), at)
                assertEquals(setOf(reference), simulation.publicHashes(at).values.toSet())
            }
        }
    }

    @Test
    fun `no phone records a script failure`() {
        seeds().take(4).forEach { seed ->
            simulate(seed) { simulation ->
                simulation.devices.forEach { (player, device) ->
                    assertEquals(emptyList(), device.fold.diagnostics, "script failures on $player")
                }
            }
        }
    }

    @Test
    fun `a phone that was offline for most of the game catches up`() {
        val faults = Simulation.Faults(offlineChance = 0.3, maxOfflineSteps = 60, publishLoss = 0.5)
        seeds().take(4).forEach { seed ->
            simulate(seed, faults, steps = 150) { simulation ->
                assertEquals(
                    1,
                    simulation
                        .publicHashes()
                        .values
                        .toSet()
                        .size,
                )
            }
        }
    }

    @Test
    fun `simulated games actually start and the bots play them`() {
        var started = 0
        var tried = 0
        var progress = 0
        var actions = 0
        seeds().forEach { seed ->
            simulate(seed) { simulation ->
                val events = simulation.relayEvents()
                if (events.any { it.type == "start" }) started++
                actions += events.count { it.type == "action" }
                tried += events.count { it.type == "action" && (it.body as? Value.Table)?.get("name")?.text == keyAction }
                if (progressed(
                        simulation.devices.values
                            .first()
                            .view(),
                    )
                ) {
                    progress++
                }
            }
        }
        assertTrue(started >= runs * 3 / 4, "only $started of $runs games started")
        assertTrue(actions > runs * 20, "only $actions actions in $runs games")
        assertTrue(tried > 0, "the bots never tried '$keyAction'")
        assertTrue(progress >= 3, "only $progress of $runs games progressed beyond the first moves")
    }

    private fun newObserverFold(): GameFold =
        GameFold({ Rules(LuaScriptHost(), definition, me = "observer", gameSeed = GAME_SEED) }, GameFold.DEFAULT_SNAPSHOT_INTERVAL)

    private fun referenceHash(
        events: List<LogEvent>,
        at: Long,
    ): String =
        newObserverFold().use { fold ->
            fold.insert(events.filter { it.scope == Scope.Game })
            fold.advanceTo(at)
            fold.publicStateHash()
        }

    private companion object {
        const val DAY = 24 * 3_600_000L
    }
}

/** The items of the first widget of this type in a view, or empty. */
internal fun Value.Table.widgetItems(
    type: String,
    key: String = "items",
): List<Value.Table> =
    this["widgets"]
        .table
        ?.items
        .orEmpty()
        .mapNotNull { it.table }
        .firstOrNull { it["type"].text == type }
        ?.get(key)
        ?.table
        ?.items
        .orEmpty()
        .mapNotNull { it.table }
