package dev.letsmoe.wayfare.simulator

import dev.letsmoe.wayfare.engine.StepResult
import dev.letsmoe.wayfare.engine.Value
import dev.letsmoe.wayfare.engine.long
import dev.letsmoe.wayfare.engine.table
import dev.letsmoe.wayfare.engine.text
import dev.letsmoe.wayfare.engine.valueOf
import dev.letsmoe.wayfare.games.BuiltInGames
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class HideAndSeekTest {
    private val minute = 60_000L
    private val params =
        valueOf(mapOf("stations" to Berlin.stations, "geo_scale" to Berlin.GEO_SCALE, "hiding_ms" to 30 * minute)) as Value.Table
    private val table =
        Table(
            BuiltInGames.definition(BuiltInGames.hideAndSeek, params),
            teams = listOf("red" to "Red", "blue" to "Blue"),
            players = mapOf("alice" to "red", "bob" to "red", "carol" to "blue"),
        )

    @AfterTest
    fun close() {
        table.devices.values.forEach { assertEquals(emptyList(), it.fold.diagnostics, "script failures on ${it.player}") }
        table.close()
    }

    private fun Value.Table.widget(type: String): Value.Table? =
        (this["widgets"].table)?.items?.map { it as Value.Table }?.firstOrNull { it["type"].text == type }

    private fun game(player: String) = table.view(player)

    @Test
    fun `the first team hides while the others wait for the head start to end`() {
        assertEquals(StepResult.Accepted, table.start())
        assertEquals("Round 1: hiding", game("carol").widget("header")?.get("title")?.text)
        val asked = table.act("carol", "ask", mapOf("question" to "radius:1000"), Berlin.alexanderplatz)
        assertIs<StepResult.Rejected>(asked)
        table.advance(30 * minute)
        assertEquals("Round 1: seeking", game("carol").widget("header")?.get("title")?.text)
    }

    @Test
    fun `the hiders phone answers a radius question on its own and both hiders draw the same cards`() {
        table.start()
        table.advance(30 * minute)
        assertEquals(StepResult.Accepted, table.act("carol", "ask", mapOf("question" to "radius:1000"), Berlin.alexanderplatz))

        val answers = table.automate("alice", Berlin.hackescherMarkt)
        assertEquals(listOf<StepResult>(StepResult.Accepted), answers)
        val question =
            game("carol")
                .widget("questions")!!["items"]
                .table!!
                .items
                .first() as Value.Table
        assertEquals("yes", question["answer"].text, "Hackescher Markt is within 1 km of Alexanderplatz")

        val aliceOffer = game("alice").widget("hand")
        val bobOffer = game("bob").widget("hand")
        assertNotNull(aliceOffer)
        assertEquals(aliceOffer, bobOffer, "teammates compute the same private draw")
        assertEquals(2, aliceOffer["cards"].table!!.items.size)
        assertEquals(null, game("carol").widget("hand"), "seekers never see the hiders' cards")
        assertEquals(1, table.publicHashes().size)
    }

    @Test
    fun `a find accepted by the hiders ends the round and their time cards are added`() {
        table.start()
        table.advance(30 * minute)
        table.act("carol", "ask", mapOf("question" to "radius:500"), Berlin.ostkreuz)
        table.automate("alice", Berlin.potsdamerPlatz)
        val offer =
            game("alice")
                .widget("hand")!!["cards"]
                .table!!
                .items
                .map { (it as Value.Table)["uid"].text!! }
        assertEquals(StepResult.Accepted, table.teamAct("alice", "keep", mapOf("cards" to listOf(offer.first()))))

        table.advance(45 * minute)
        assertEquals(StepResult.Accepted, table.act("carol", "found", emptyMap(), Berlin.potsdamerPlatz))
        val claim =
            game("alice")
                .widget("claims")!!["items"]
                .table!!
                .items
                .first() as Value.Table
        assertEquals(StepResult.Accepted, table.act("bob", "claim_accept", mapOf("claim" to claim["id"].text)))

        table.automate("alice", Berlin.potsdamerPlatz)
        val board =
            game("carol")
                .widget("scoreboard")!!["rows"]
                .table!!
                .items
                .first() as Value.Table
        val seekTime = 45 * minute
        assertTrue(board["score"].long!! >= seekTime, "score includes the 45 minutes of seeking: $board")
        assertEquals("red", board["team"].text)
        assertEquals(1, table.publicHashes().size)
    }

    @Test
    fun `a second question waits for the answer to the first`() {
        table.start()
        table.advance(30 * minute)
        table.act("carol", "ask", mapOf("question" to "radius:1000"), Berlin.alexanderplatz)
        assertIs<StepResult.Rejected>(table.act("carol", "ask", mapOf("question" to "radius:2000"), Berlin.alexanderplatz))
    }
}
