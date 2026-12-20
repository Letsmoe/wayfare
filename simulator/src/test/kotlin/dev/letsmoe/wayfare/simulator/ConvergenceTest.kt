package dev.letsmoe.wayfare.simulator

import dev.letsmoe.wayfare.engine.GameDefinition
import dev.letsmoe.wayfare.engine.GameFold
import dev.letsmoe.wayfare.engine.LogEvent
import dev.letsmoe.wayfare.engine.Rules
import dev.letsmoe.wayfare.engine.Scope
import dev.letsmoe.wayfare.engine.Value
import dev.letsmoe.wayfare.engine.toHex
import dev.letsmoe.wayfare.engine.valueOf
import dev.letsmoe.wayfare.games.BuiltInGames
import dev.letsmoe.wayfare.lua.LuaScriptHost
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The engine's central promise: however events travel, every phone ends up with the same game.
 * Each test runs many seeded simulations; a failure prints its seed so it can be replayed.
 */
class ConvergenceTest {
    private val runs = System.getProperty("wayfare.simRuns")?.toInt() ?: 12
    private val minute = 60_000L

    private val hideAndSeek: GameDefinition =
        BuiltInGames.definition(
            BuiltInGames.hideAndSeek,
            valueOf(
                mapOf(
                    "stations" to Berlin.stations,
                    "geo_scale" to Berlin.GEO_SCALE,
                    "hiding_ms" to 10 * minute,
                    "max_seek_ms" to 60 * minute,
                ),
            ) as Value.Table,
        )

    private val teams = listOf("red" to "Red", "blue" to "Blue", "green" to "Green")
    private val players = mapOf("ana" to "red", "ben" to "red", "cem" to "blue", "dia" to "blue", "eli" to "green")

    private fun simulate(
        seed: Long,
        faults: Simulation.Faults = Simulation.Faults(),
        steps: Int = 120,
        check: (Simulation) -> Unit,
    ) {
        Simulation(hideAndSeek, teams, players, faults, seed).use { simulation ->
            try {
                simulation.run(steps)
                simulation.heal()
                check(simulation)
            } catch (failure: Throwable) {
                throw AssertionError("simulation seed $seed failed: ${failure.message}", failure)
            }
        }
    }

    private fun seeds(): List<Long> = (1..runs).map { Random(it * 7919L).nextLong() }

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
                val reference = referenceHash(simulation.relayEvents(), at = simulation.now + DAY)
                assertEquals(setOf(reference), simulation.publicHashes(simulation.now + DAY).values.toSet())
            }
        }
    }

    @Test
    fun `teammates end with the same private state`() {
        seeds().forEach { seed ->
            simulate(seed) { simulation ->
                simulation.publicHashes()
                players.values.toSet().forEach { team ->
                    val members = players.filterValues { it == team }.keys
                    val states =
                        members
                            .map {
                                simulation.devices
                                    .getValue(it)
                                    .fold
                                    .stateBytes()
                                    .toHex()
                            }.toSet()
                    assertEquals(1, states.size, "team $team disagrees about its private state")
                }
            }
        }
    }

    @Test
    fun `the order and grouping of arriving events does not matter`() {
        seeds().take(4).forEach { seed ->
            simulate(seed) { simulation ->
                val events = simulation.relayEvents().filter { it.scope == Scope.Game }
                val reference = referenceHash(events, at = simulation.now + DAY)
                val random = Random(seed)
                repeat(3) {
                    newObserverFold().use { fold ->
                        events.shuffled(random).chunked(random.nextInt(1, 20)).forEach { fold.insert(it) }
                        fold.advanceTo(simulation.now + DAY)
                        assertEquals(reference, fold.publicStateHash())
                    }
                }
            }
        }
    }

    @Test
    fun `how often snapshots are taken does not change the result`() {
        seeds().take(3).forEach { seed ->
            simulate(seed) { simulation ->
                val events = simulation.relayEvents().filter { it.scope == Scope.Game }.shuffled(Random(seed))
                val hashes =
                    listOf(1, 3, 1000).map { interval ->
                        newObserverFold(interval).use { fold ->
                            events.forEach { fold.insert(listOf(it)) }
                            fold.advanceTo(simulation.now + DAY)
                            fold.publicStateHash()
                        }
                    }
                assertEquals(1, hashes.toSet().size, "snapshot intervals disagree: $hashes")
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
    fun `simulated games actually get played`() {
        var started = 0
        var actions = 0
        seeds().forEach { seed ->
            simulate(seed) { simulation ->
                val events = simulation.relayEvents()
                if (events.any { it.type == "start" }) started++
                actions += events.count { it.type == "action" }
            }
        }
        assertTrue(started >= runs * 3 / 4, "only $started of $runs games started")
        assertTrue(actions > runs * 20, "only $actions actions in $runs games")
    }

    private fun newObserverFold(snapshotInterval: Int = GameFold.DEFAULT_SNAPSHOT_INTERVAL): GameFold =
        GameFold({ Rules(LuaScriptHost(), hideAndSeek, me = "observer", gameSeed = GAME_SEED) }, snapshotInterval)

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
