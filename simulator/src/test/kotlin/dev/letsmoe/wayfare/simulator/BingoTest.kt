package dev.letsmoe.wayfare.simulator

import dev.letsmoe.wayfare.engine.StepResult
import dev.letsmoe.wayfare.engine.Value
import dev.letsmoe.wayfare.engine.long
import dev.letsmoe.wayfare.engine.table
import dev.letsmoe.wayfare.engine.text
import dev.letsmoe.wayfare.engine.valueOf
import dev.letsmoe.wayfare.games.BuiltInGames
import dev.letsmoe.wayfare.games.GamesLua
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BingoTest {
    private val minute = 60_000L
    private val hour = 60 * minute
    private val photo = mapOf("thumb" to "AAAA")

    private var table: Table? = null

    private fun create(extra: Map<String, Any?> = emptyMap()): Table {
        val params = mapOf("size" to 3, "geo_scale" to Berlin.GEO_SCALE, "duration_ms" to 3 * hour) + extra
        val created =
            Table(
                BuiltInGames.definition(BuiltInGames.bingo, valueOf(params) as Value.Table),
                teams = listOf("red" to "Red", "blue" to "Blue"),
                players = mapOf("ana" to "red", "ben" to "red", "cem" to "blue", "dia" to "blue"),
            )
        table = created
        return created
    }

    private fun play(extra: Map<String, Any?> = emptyMap()): Table = create(extra).also { assertEquals(StepResult.Accepted, it.start()) }

    @AfterTest
    fun close() {
        table?.devices?.values?.forEach { assertEquals(emptyList(), it.fold.diagnostics, "script failures on ${it.player}") }
        table?.close()
    }

    private fun Table.cells(player: String = "ana"): List<Value.Table> = view(player).widgetItems("bingo", "cells")

    private fun Table.textOf(cell: String): String = cells().first { it["id"].text == cell }["text"].text!!

    private fun Table.ownerOf(cell: String): String? = cells().first { it["id"].text == cell }["owner"].text

    private fun Table.choices(player: String): List<String> =
        view(player).widgetItems("actions", "actions").flatMap { spec ->
            spec["fields"]
                .table
                ?.items
                .orEmpty()
                .mapNotNull { it.table }
                .filter { it["name"].text == "cell" }
                .flatMap {
                    it["options"]
                        .table
                        ?.items
                        .orEmpty()
                        .mapNotNull { option -> option.table?.get("value")?.text }
                }
        }

    private fun Table.winner(): String? = view("ana")["result"].table?.get("winner")?.text

    private fun Table.finished(): Boolean = view("ana")["phase"].text == "finished"

    private fun Table.submit(
        by: String,
        cell: String,
    ): StepResult {
        advance(1_000)
        return act(by, "complete", mapOf("cell" to cell, "photo" to photo))
    }

    /** The open claim of this team for the square, as the judges see it. */
    private fun Table.claimFor(
        judge: String,
        cell: String,
    ): String =
        view(judge).widgetItems("claims").first { it["status"].text == "open" && textOf(cell) in it["text"].text.orEmpty() }["id"].text!!

    /** [by] claims the square and the other team's [judge] accepts. */
    private fun Table.take(
        by: String,
        judge: String,
        cell: String,
    ) {
        assertEquals(StepResult.Accepted, submit(by, cell))
        assertEquals(StepResult.Accepted, act(judge, "claim_accept", mapOf("claim" to claimFor(judge, cell))))
    }

    @Test
    fun `the board has size times size distinct squares for every allowed size`() {
        for (size in 3..5) {
            val game = play(mapOf("size" to size))
            val cells = game.cells()
            assertEquals(size * size, cells.size)
            val ids = cells.map { it["id"].text }
            assertEquals((1..size).flatMap { row -> (1..size).map { col -> "r${row}c$col" } }, ids)
            assertEquals(size * size, cells.map { it["text"].text }.toSet().size, "squares are distinct")
            assertTrue(cells.all { it["owner"].text == null })
            assertEquals(size.toLong(), game.view("ana").widgetItemsOf("bingo")["size"].long)
            game.close()
            table = null
        }
    }

    private fun Value.Table.widgetItemsOf(type: String): Value.Table =
        this["widgets"]
            .table!!
            .items
            .mapNotNull { it.table }
            .first { it["type"].text == type }

    @Test
    fun `all teams see the same board, drawn from public randomness`() {
        val game = play()
        assertEquals(game.cells("ana"), game.cells("cem"))
        assertEquals(1, game.publicHashes().size)
    }

    @Test
    fun `a pool replaces the built-in squares and is topped up when it is too small`() {
        val pool = (1..9).map { "Custom square $it" }
        val full = play(mapOf("pool" to pool))
        assertEquals(pool.toSet(), full.cells().map { it["text"].text }.toSet())
        full.close()
        table = null

        val small = play(mapOf("pool" to listOf("Only one", "Only one", "Another")))
        val texts = small.cells().map { it["text"].text }
        assertEquals(9, texts.toSet().size)
        assertTrue("Only one" in texts && "Another" in texts)
    }

    @Test
    fun `a board size outside three to five cannot start`() {
        val game = create(mapOf("size" to 6))
        assertIs<StepResult.Rejected>(game.start())
    }

    @Test
    fun `the built-in pool has at least fifty different squares`() {
        val source = GamesLua.sources.getValue("bingo/challenges")
        val texts = Regex("(?m)^ {2}\"(.*)\",$").findAll(source).map { it.groupValues[1] }.toList()
        assertTrue(texts.size >= 50, "only ${texts.size} squares")
        assertEquals(texts.size, texts.toSet().size)
    }

    @Test
    fun `completing a square needs a photo and a real square`() {
        val game = play()
        assertIs<StepResult.Rejected>(game.act("ana", "complete", mapOf("cell" to "r1c1")))
        assertIs<StepResult.Rejected>(game.act("ana", "complete", mapOf("cell" to "r4c1", "photo" to photo)))
        assertIs<StepResult.Rejected>(game.act("ana", "complete", mapOf("cell" to "r0c1", "photo" to photo)))
        assertIs<StepResult.Rejected>(game.act("ana", "complete", mapOf("cell" to "nonsense", "photo" to photo)))
        assertEquals(StepResult.Accepted, game.act("ana", "complete", mapOf("cell" to "r1c1", "photo" to photo)))
    }

    @Test
    fun `the first accepted claim owns a square and later claims change nothing`() {
        val game = play()
        game.submit("ana", "r2c2")
        game.submit("cem", "r2c2")
        assertEquals(StepResult.Accepted, game.act("dia", "claim_accept", mapOf("claim" to game.openClaimBy("dia", "red"))))
        assertEquals("red", game.ownerOf("r2c2"))

        assertEquals(StepResult.Accepted, game.act("ben", "claim_accept", mapOf("claim" to game.openClaimBy("ben", "blue"))))
        assertEquals("red", game.ownerOf("r2c2"), "blue's claim was accepted too late")
        assertTrue(
            game
                .view("ana")["feed"]
                .table!!
                .items
                .any {
                    "already belongs" in
                        it.table
                            ?.get("text")
                            ?.text
                            .orEmpty()
                },
        )
        assertIs<StepResult.Rejected>(game.submit("cem", "r2c2"), "a square that has an owner is closed")
    }

    private fun Table.openClaimBy(
        judge: String,
        team: String,
    ): String = view(judge).widgetItems("claims").first { it["status"].text == "open" && it["team"].text == team }["id"].text!!

    @Test
    fun `a team cannot hold two open claims for the same square`() {
        val game = play()
        assertEquals(StepResult.Accepted, game.submit("ana", "r1c1"))
        val again = game.submit("ben", "r1c1")
        assertIs<StepResult.Rejected>(again)
        assertTrue("open" in again.reason, again.reason)
        assertEquals(StepResult.Accepted, game.submit("ben", "r1c2"), "another square is fine")
        assertEquals(StepResult.Accepted, game.submit("cem", "r1c1"), "the other team may claim it too")
    }

    @Test
    fun `a rejected claim frees the square for another try`() {
        val game = play()
        game.submit("ana", "r3c3")
        val claim = game.claimFor("cem", "r3c3")
        game.act("cem", "claim_dispute", mapOf("claim" to claim))
        game.act("cem", "claim_vote", mapOf("claim" to claim, "accept" to false))
        game.act("dia", "claim_vote", mapOf("claim" to claim, "accept" to false))
        assertNull(game.ownerOf("r3c3"))
        assertEquals(StepResult.Accepted, game.submit("ben", "r3c3"))
    }

    @Test
    fun `the form offers only squares without an owner or an open claim of the team`() {
        val game = play()
        assertEquals(9, game.choices("ana").size)
        game.submit("ana", "r1c1")
        assertEquals(8, game.choices("ben").size)
        assertTrue("r1c1" !in game.choices("ben"))
        assertTrue("r1c1" in game.choices("cem"), "the other team can still claim it")
        game.act("cem", "claim_accept", mapOf("claim" to game.claimFor("cem", "r1c1")))
        assertTrue("r1c1" !in game.choices("cem"), "owned squares are closed for everybody")
        assertEquals(8, game.choices("dia").size)
    }

    @Test
    fun `a claim that nobody objects to is accepted when its window closes`() {
        val game = play()
        game.submit("cem", "r1c3")
        assertNull(game.ownerOf("r1c3"))
        game.advance(11 * minute)
        assertEquals("blue", game.ownerOf("r1c3"))
    }

    private fun assertLineWins(
        line: List<String>,
        other: String,
    ) {
        val game = play()
        // A square owned by the other team on the way keeps the line from counting, so own the rest first.
        val (first, rest) = line.first() to line.drop(1)
        game.take("cem", "ana", other)
        game.take("ana", "cem", first)
        rest.dropLast(1).forEach { game.take("ana", "cem", it) }
        assertTrue(!game.finished(), "an incomplete line does not end the game: $line")
        game.take("ana", "cem", rest.last())
        assertTrue(game.finished(), "owning $line ends the game")
        assertEquals("red", game.winner())
        assertIs<StepResult.Rejected>(game.submit("cem", "r3c1"))
        assertTrue(game.view("cem")["phase"].text == "finished")
        game.close()
        table = null
    }

    @Test
    fun `owning a whole row wins`() = assertLineWins(listOf("r2c1", "r2c2", "r2c3"), other = "r1c1")

    @Test
    fun `owning a whole column wins`() = assertLineWins(listOf("r1c3", "r2c3", "r3c3"), other = "r1c1")

    @Test
    fun `owning the diagonal from the top left wins`() = assertLineWins(listOf("r1c1", "r2c2", "r3c3"), other = "r1c2")

    @Test
    fun `owning the diagonal from the top right wins`() = assertLineWins(listOf("r1c3", "r2c2", "r3c1"), other = "r1c1")

    @Test
    fun `a line needs one team to own every square of it`() {
        val game = play()
        game.take("ana", "cem", "r1c1")
        game.take("cem", "ana", "r1c2")
        game.take("ana", "cem", "r1c3")
        game.take("cem", "ana", "r2c1")
        game.take("ana", "cem", "r2c3")
        game.take("cem", "ana", "r3c3")
        assertTrue(!game.finished(), "nobody has a line yet")
    }

    @Test
    fun `a larger board needs a longer line`() {
        val game = play(mapOf("size" to 4))
        listOf("r1c1", "r1c2", "r1c3").forEach { game.take("ana", "cem", it) }
        assertTrue(!game.finished(), "three in a row is not enough on a 4 x 4 board")
        game.take("ana", "cem", "r1c4")
        assertEquals("red", game.winner())
    }

    @Test
    fun `when time runs out the team with the most squares wins`() {
        val game = play()
        game.take("ana", "cem", "r1c1")
        game.take("cem", "ana", "r2c2")
        game.take("dia", "ben", "r3c1")
        game.advance(3 * hour)
        assertTrue(game.finished())
        assertEquals("blue", game.winner())
        val rows = game.view("ana").widgetItems("scoreboard", "rows")
        assertEquals(listOf("blue", "red"), rows.map { it["team"].text })
        assertEquals(listOf(2L, 1L), rows.map { it["score"].long })
    }

    @Test
    fun `equal squares when time runs out leave nobody the winner`() {
        val game = play()
        game.take("ana", "cem", "r1c1")
        game.take("cem", "ana", "r3c3")
        game.advance(3 * hour)
        assertTrue(game.finished())
        assertNull(game.winner())
    }

    @Test
    fun `a game nobody played ends without a winner`() {
        val game = play()
        game.advance(3 * hour)
        assertTrue(game.finished())
        assertNull(game.winner())
        assertEquals(1, game.publicHashes().size)
    }
}
