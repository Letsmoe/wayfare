package dev.letsmoe.wayfare.simulator

import dev.letsmoe.wayfare.engine.GeoPoint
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
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ClaimTheMapTest {
    private val minute = 60_000L
    private val hour = 60 * minute

    // The four test districts: Alexanderplatz is in the northeast, Hackescher Markt in the northwest,
    // Potsdamer Platz in the southwest, Ostkreuz in the southeast.
    private val ne = Berlin.alexanderplatz
    private val nw = Berlin.hackescherMarkt
    private val sw = Berlin.potsdamerPlatz
    private val se = Berlin.ostkreuz

    private var table: Table? = null

    private fun play(extra: Map<String, Any?> = emptyMap()): Table {
        val params =
            mapOf(
                "regions" to Berlin.districts,
                "geo_scale" to Berlin.GEO_SCALE,
                "duration_ms" to 10 * hour,
                "veto_penalty_ms" to minute,
            ) + extra
        val created =
            Table(
                BuiltInGames.definition(BuiltInGames.claimTheMap, valueOf(params) as Value.Table),
                teams = listOf("red" to "Red", "blue" to "Blue"),
                players = mapOf("ana" to "red", "ben" to "red", "cem" to "blue", "dia" to "blue"),
            )
        table = created
        assertEquals(StepResult.Accepted, created.start())
        return created
    }

    @AfterTest
    fun close() {
        table?.devices?.values?.forEach { assertEquals(emptyList(), it.fold.diagnostics, "script failures on ${it.player}") }
        table?.close()
    }

    private fun Value.Table.widget(type: String): Value.Table? =
        this["widgets"]
            .table
            ?.items
            ?.mapNotNull { it.table }
            ?.firstOrNull { it["type"].text == type }

    private fun Table.actionsOf(player: String): Set<String> =
        view(player).widgetItems("actions", "actions").mapNotNull { it["action"].text }.toSet()

    private fun Table.cardValue(player: String): Long? = view(player).widget("card")?.get("value")?.long

    private fun Table.zone(
        region: String,
        player: String = "ana",
    ): Value.Table = view(player).widgetItems("map", "zones").first { it["id"].text == "region:$region" }

    private fun Table.owner(region: String): String? = zone(region)["owner"].text

    private fun Table.strengthOf(region: String): Long? =
        Regex("strength (\\d+)")
            .find(zone(region)["label"].text.orEmpty())
            ?.groupValues
            ?.get(1)
            ?.toLong()

    private fun Table.feed(player: String = "ana"): List<String> =
        view(player)["feed"]
            .table
            ?.items
            .orEmpty()
            .mapNotNull { it.table?.get("text")?.text }

    private fun Table.openClaim(player: String): String =
        view(player).widgetItems("claims").first { it["status"].text == "open" }["id"].text!!

    /** Draws at [at] until the card's value passes [wanted]; other cards are vetoed and the penalty waited out. */
    private fun Table.drawWith(
        player: String,
        at: GeoPoint,
        wanted: (Long) -> Boolean = { true },
    ): Long {
        repeat(300) {
            assertEquals(StepResult.Accepted, act(player, "draw", at = at))
            val value = assertNotNull(cardValue(player), "a drawn challenge shows as a card")
            if (wanted(value)) return value
            assertEquals(StepResult.Accepted, act(player, "veto"))
            advance(minute + 1)
        }
        error("no suitable card came up")
    }

    /** [by] completes the challenge they hold at [at] and [judge], from the other team, accepts the claim. */
    private fun Table.completeAndAccept(
        by: String,
        judge: String,
        at: GeoPoint,
    ) {
        assertEquals(StepResult.Accepted, act(by, "complete", mapOf("photo" to mapOf("thumb" to "AAAA")), at))
        assertEquals(StepResult.Accepted, act(judge, "claim_accept", mapOf("claim" to openClaim(judge))))
    }

    private fun Table.claim(
        by: String,
        judge: String,
        at: GeoPoint,
        wanted: (Long) -> Boolean = { true },
    ): Long = drawWith(by, at, wanted).also { completeAndAccept(by, judge, at) }

    private fun Table.winner(): String? = view("ana")["result"].table?.get("winner")?.text

    @Test
    fun `a team can only draw while standing inside a region`() {
        val game = play()
        assertIs<StepResult.Rejected>(game.act("ana", "draw", at = Berlin.munich))
        assertIs<StepResult.Rejected>(game.act("ana", "draw"))
        assertEquals(StepResult.Accepted, game.act("ana", "draw", at = ne))
        assertNotNull(game.cardValue("ben"), "the whole team sees the card")
    }

    @Test
    fun `a team holds one challenge at a time`() {
        val game = play()
        game.act("ana", "draw", at = ne)
        assertIs<StepResult.Rejected>(game.act("ben", "draw", at = ne))
        assertIs<StepResult.Rejected>(game.act("ana", "draw", at = nw))
        assertEquals(StepResult.Accepted, game.act("cem", "draw", at = ne), "the other team draws its own")
    }

    @Test
    fun `the view offers only the actions that apply`() {
        val game = play()
        assertEquals(setOf("draw"), game.actionsOf("ana"))
        game.act("ana", "draw", at = ne)
        assertEquals(setOf("complete", "veto"), game.actionsOf("ben"))
        assertEquals(setOf("draw"), game.actionsOf("cem"))
        game.act("ana", "complete", at = ne)
        assertEquals(emptySet(), game.actionsOf("ana"), "nothing to do while the claim is judged")
        assertTrue(game.view("ana").widget("card") != null)
    }

    @Test
    fun `a challenge can only be completed inside its region and with a location`() {
        val game = play()
        game.act("ana", "draw", at = ne)
        assertIs<StepResult.Rejected>(game.act("ana", "complete"))
        assertIs<StepResult.Rejected>(game.act("ana", "complete", at = sw))
        assertEquals(StepResult.Accepted, game.act("ana", "complete", at = ne))
        assertIs<StepResult.Rejected>(game.act("ben", "complete", at = ne), "a second claim for the same card")
    }

    @Test
    fun `a veto discards the card and the team cannot draw until the penalty has passed`() {
        val game = play(mapOf("veto_penalty_ms" to 10 * minute))
        game.act("ana", "draw", at = ne)
        assertEquals(StepResult.Accepted, game.act("ben", "veto"))
        assertNull(game.cardValue("ana"))
        assertFalse("draw" in game.actionsOf("ana"), "the draw button is hidden during the penalty")
        assertNotNull(game.view("ana").widget("timer"), "a timer shows when drawing opens again")

        game.advance(9 * minute)
        val early = game.act("ana", "draw", at = ne)
        assertIs<StepResult.Rejected>(early)
        assertTrue("min" in early.reason, "the refusal says how long to wait: ${early.reason}")
        assertEquals(StepResult.Accepted, game.act("cem", "draw", at = ne), "only the vetoing team waits")

        game.advance(2 * minute)
        assertEquals(setOf("draw"), game.actionsOf("ana"))
        assertEquals(StepResult.Accepted, game.act("ana", "draw", at = ne))
    }

    @Test
    fun `an accepted claim on a free region gives the team that region with the card's value as strength`() {
        val game = play()
        val value = game.claim("ana", "cem", ne)
        assertEquals("red", game.owner("ne"))
        assertEquals(value, game.strengthOf("ne"))
        assertNull(game.owner("nw"))
        assertEquals(setOf("draw"), game.actionsOf("ana"), "the card is spent and the team may draw again")
        val rows = game.view("cem").widgetItems("scoreboard", "rows")
        assertEquals("red", rows.first()["team"].text)
        assertEquals(1L, rows.first()["score"].long)
        assertTrue("total strength $value" in rows.first()["detail"].text.orEmpty())
    }

    @Test
    fun `a claim that nobody objects to is accepted when its window closes`() {
        val game = play()
        game.drawWith("ana", ne)
        game.act("ana", "complete", at = ne)
        assertNull(game.owner("ne"))
        game.advance(11 * minute)
        assertEquals("red", game.owner("ne"))
    }

    @Test
    fun `a team cannot draw in a region it already owns`() {
        val game = play()
        game.claim("ana", "cem", ne)
        val refused = game.act("ana", "draw", at = ne)
        assertIs<StepResult.Rejected>(refused)
        assertTrue("already owns" in refused.reason)
        assertEquals(StepResult.Accepted, game.act("ana", "draw", at = nw))
    }

    @Test
    fun `a rejected claim discards the challenge without a penalty`() {
        val game = play()
        game.drawWith("ana", sw)
        game.act("ana", "complete", at = sw)
        val claim = game.openClaim("cem")
        assertEquals(StepResult.Accepted, game.act("cem", "claim_dispute", mapOf("claim" to claim)))
        game.act("cem", "claim_vote", mapOf("claim" to claim, "accept" to false))
        game.act("dia", "claim_vote", mapOf("claim" to claim, "accept" to false))
        assertNull(game.owner("sw"))
        assertNull(game.cardValue("ana"), "the challenge is gone")
        assertEquals(StepResult.Accepted, game.act("ben", "draw", at = sw), "no waiting after a rejection")
    }

    @Test
    fun `a team that withdraws its claim keeps the challenge and may claim again`() {
        val game = play()
        game.drawWith("ana", se)
        game.act("ana", "complete", at = se)
        assertEquals(StepResult.Accepted, game.act("ben", "claim_withdraw", mapOf("claim" to game.openClaim("ana"))))
        assertEquals(setOf("complete", "veto"), game.actionsOf("ana"))
        game.completeAndAccept("ana", "cem", se)
        assertEquals("red", game.owner("se"))
    }

    @Test
    fun `a steal needs a strictly higher value`() {
        val game = play()
        val held = game.claim("ana", "cem", ne) { it in 2..4 }

        // Equal and lower values change nothing; the feed says so.
        game.drawWith("cem", ne) { it <= held }
        game.completeAndAccept("cem", "ana", ne)
        assertEquals("red", game.owner("ne"))
        assertEquals(held, game.strengthOf("ne"))
        assertTrue(game.feed("dia").any { "does not beat" in it }, "the feed explains why nothing changed")

        // A higher value takes the region and its new strength.
        val higher = game.claim("cem", "ana", ne) { it > held }
        assertEquals("blue", game.owner("ne"))
        assertEquals(higher, game.strengthOf("ne"))
        assertTrue(game.feed().any { "took" in it })
    }

    @Test
    fun `a region at full strength cannot be challenged at all`() {
        val game = play()
        game.claim("ana", "cem", ne) { it == 5L }
        assertIs<StepResult.Rejected>(game.act("cem", "draw", at = ne))
    }

    @Test
    fun `a region claimed in the last minutes cannot be stolen`() {
        val game = play(mapOf("duration_ms" to hour))
        // Blue draws in the free region early and holds the card until it is too late.
        game.drawWith("cem", ne)
        game.advance(50 * minute)
        game.claim("ana", "dia", ne)
        assertEquals("red", game.owner("ne"))
        assertTrue("locked" in game.zone("ne")["label"].text.orEmpty())

        game.completeAndAccept("cem", "ana", ne)
        assertEquals("red", game.owner("ne"), "the late claim is accepted but cannot take the region")
        assertTrue(game.feed().any { "too late" in it })
        val refused = game.act("dia", "draw", at = ne)
        assertIs<StepResult.Rejected>(refused)
        assertTrue("locked" in refused.reason)
    }

    @Test
    fun `when time runs out the team with the most regions wins`() {
        val game = play(mapOf("duration_ms" to 3 * hour))
        game.claim("ana", "cem", ne)
        game.claim("ana", "cem", nw)
        game.claim("cem", "ana", sw)
        game.advance(3 * hour)
        assertEquals("finished", game.view("ben")["phase"].text)
        assertEquals("red", game.winner())
        assertIs<StepResult.Rejected>(game.act("cem", "draw", at = se), "nothing happens after the end")
    }

    @Test
    fun `equal region counts are decided by total strength`() {
        val game = play(mapOf("duration_ms" to 5 * hour))
        game.claim("ana", "cem", ne) { it == 4L }
        game.claim("cem", "ana", sw) { it == 2L }
        game.advance(5 * hour)
        assertEquals("red", game.winner())
    }

    @Test
    fun `equal regions and equal strength leave nobody the winner`() {
        val game = play(mapOf("duration_ms" to 5 * hour))
        game.claim("ana", "cem", ne) { it == 3L }
        game.claim("cem", "ana", sw) { it == 3L }
        game.advance(5 * hour)
        assertEquals("finished", game.view("ana")["phase"].text)
        assertNull(game.winner())
    }

    @Test
    fun `a game nobody played ends without a winner`() {
        val game = play(mapOf("duration_ms" to hour))
        game.advance(hour)
        assertEquals("finished", game.view("ana")["phase"].text)
        assertNull(game.winner())
        assertEquals(1, game.publicHashes().size)
    }

    @Test
    fun `the built-in deck holds about forty challenges of every value from one to five`() {
        val source = GamesLua.sources.getValue("claim_the_map/challenges")
        val values = Regex("value = (\\d)").findAll(source).map { it.groupValues[1].toInt() }.toList()
        assertTrue(values.size >= 40, "only ${values.size} challenges")
        assertEquals(setOf(1, 2, 3, 4, 5), values.toSet())
        assertEquals(
            values.size,
            Regex("""id = "(\w+)"""")
                .findAll(source)
                .map { it.groupValues[1] }
                .toSet()
                .size,
            "ids are unique",
        )
    }
}
