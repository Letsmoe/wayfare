package dev.letsmoe.wayfare.simulator

import dev.letsmoe.wayfare.engine.StepResult
import dev.letsmoe.wayfare.engine.Value
import dev.letsmoe.wayfare.engine.table
import dev.letsmoe.wayfare.engine.text
import dev.letsmoe.wayfare.engine.valueOf
import dev.letsmoe.wayfare.games.BuiltInGames
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/** The example game of docs/game-authoring.md works as the guide says. */
class ExampleRaceTest {
    private val params = valueOf(mapOf("stations" to Berlin.stations, "geo_scale" to Berlin.GEO_SCALE, "goal" to 2)) as Value.Table
    private val table =
        Table(
            BuiltInGames.definition("example_race", params),
            teams = listOf("red" to "Red", "blue" to "Blue"),
            players = mapOf("ana" to "red", "ben" to "blue"),
        )

    @AfterTest
    fun close() {
        table.devices.values.forEach { assertEquals(emptyList(), it.fold.diagnostics) }
        table.close()
    }

    @Test
    fun `a check-in only counts at the station`() {
        table.start()
        assertIs<StepResult.Rejected>(table.act("ana", "check_in", mapOf("station" to "alex"), Berlin.ostkreuz))
        assertEquals(StepResult.Accepted, table.act("ana", "check_in", mapOf("station" to "alex"), Berlin.alexanderplatz))
        assertIs<StepResult.Rejected>(table.act("ana", "check_in", mapOf("station" to "alex"), Berlin.alexanderplatz))
    }

    @Test
    fun `the first team to reach the goal wins`() {
        table.start()
        table.act("ana", "check_in", mapOf("station" to "alex"), Berlin.alexanderplatz)
        table.act("ana", "check_in", mapOf("station" to "hacke"), Berlin.hackescherMarkt)
        val view = table.view("ben")
        assertEquals("finished", view["phase"].text)
        assertEquals("red", view["result"].table?.get("winner")?.text)
    }

    @Test
    fun `when time runs out the team with most check-ins wins`() {
        table.start()
        table.act("ben", "check_in", mapOf("station" to "potsdam"), Berlin.potsdamerPlatz)
        table.advance(3 * 60 * 60 * 1000L)
        assertEquals(
            "blue",
            table
                .view("ana")["result"]
                .table
                ?.get("winner")
                ?.text,
        )
    }
}
