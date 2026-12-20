package dev.letsmoe.wayfare.simulator

import dev.letsmoe.wayfare.engine.StepResult
import dev.letsmoe.wayfare.engine.bool
import dev.letsmoe.wayfare.engine.table
import dev.letsmoe.wayfare.engine.text
import dev.letsmoe.wayfare.games.GamesLua
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Zones, the board, attempts and claims, the finish and the end of Race. Cards are in [RaceCardsTest]. */
class RaceTest {
    private val minute = RaceParams.MINUTE
    private val hour = RaceParams.HOUR
    private val ne = RaceParams.ne
    private val nw = RaceParams.nw
    private val sw = RaceParams.sw
    private val se = RaceParams.se

    private var game: RaceGame? = null

    private fun play(extra: Map<String, Any?> = emptyMap()): RaceGame = RaceGame(extra).also { game = it }

    @AfterTest
    fun close() {
        game?.close()
    }

    private fun RaceGame.count(
        text: String,
        player: String = "ana",
    ) = feed(player).count { text in it }

    @Test
    fun `teams start in the zone of the start point`() {
        val race = play()
        assertContains(race.zoneLabel("ne"), "you are here")
        assertEquals(6, race.board("ana").size)
        assertEquals(race.board("ana"), race.board("eli"), "the board is public")
    }

    @Test
    fun `a team that enters a zone is announced and leaving a locked zone raises a warning`() {
        val race = play()
        assertEquals(StepResult.Accepted, race.act("ana", "enter", mapOf("zone" to "nw"), nw))
        assertEquals(1, race.count("Red entered Northwest", "eli"))
        assertEquals(1, race.count("Red left Northeast without unlocking it", "eli"))

        // The same zone twice, and a position that is not in the named zone, are refused.
        assertIs<StepResult.Rejected>(race.act("ben", "enter", mapOf("zone" to "nw"), nw))
        assertIs<StepResult.Rejected>(race.act("ben", "enter", mapOf("zone" to "sw"), nw))
        assertIs<StepResult.Rejected>(race.act("ben", "enter", mapOf("zone" to "nowhere")))
    }

    @Test
    fun `grey areas are free and returning to the same zone raises no second warning`() {
        val race = play()
        race.act("ana", "enter", mapOf("zone" to "nw"), nw)
        assertEquals(StepResult.Accepted, race.act("ana", "enter", mapOf("zone" to ""), Berlin.munich))
        assertEquals(1, race.count("Red left"), "leaving into a grey area is not a new zone")
        race.act("ana", "enter", mapOf("zone" to "nw"), nw)
        assertEquals(1, race.count("Red left Northeast"), "Northwest was the last zone, so nothing else is reported")
        race.act("ana", "enter", mapOf("zone" to "sw"), sw)
        assertEquals(1, race.count("Red left Northwest without unlocking it"))
    }

    @Test
    fun `a team's phone reports its zone by itself`() {
        val race = play()
        val sent = race.automate("cem", sw)
        assertEquals(listOf<StepResult>(StepResult.Accepted), sent)
        assertEquals(1, race.count("Blue entered Southwest", "ana"))
        assertEquals(emptyList(), race.automate("dia", sw).filterIsInstance<StepResult.Accepted>(), "nothing more to report")
        assertEquals(1, race.table.publicHashes().size)
    }

    @Test
    fun `an unlocked zone can be left without a warning`() {
        val race = play()
        race.completeChallenge("ana", ne)
        race.act("ana", "enter", mapOf("zone" to "se"), se)
        assertEquals(0, race.count("without unlocking"))
        assertEquals(1, race.count("Red entered Southeast"))
    }

    @Test
    fun `an attempt needs a position inside a zone and a challenge on the board`() {
        val race = play()
        val first = race.board("ana").first()
        assertIs<StepResult.Rejected>(race.act("ana", "attempt", mapOf("challenge" to first)))
        assertIs<StepResult.Rejected>(race.act("ana", "attempt", mapOf("challenge" to first), Berlin.munich))
        assertIs<StepResult.Rejected>(race.act("ana", "attempt", mapOf("challenge" to "nope"), ne))
        assertEquals(StepResult.Accepted, race.act("ana", "attempt", mapOf("challenge" to first), ne))
        assertIs<StepResult.Rejected>(race.act("ben", "attempt", mapOf("challenge" to race.board("ana")[1]), ne), "one attempt at a time")
        assertEquals(
            StepResult.Accepted,
            race.act("cem", "attempt", mapOf("challenge" to first), ne),
            "the other teams attempt on their own",
        )
    }

    @Test
    fun `a completed challenge unlocks the zone, refills the board and pays the card pulls`() {
        val race = play()
        val before = race.board("ana")
        val done = race.completeChallenge("ana", ne)

        assertEquals(1, race.unlocked("red"))
        assertEquals(0, race.unlocked("blue"))
        assertEquals("success", race.zoneTone("ne"))
        assertEquals(6, race.board("eli").size, "the board is refilled")
        assertFalse(done in race.board("eli"))
        assertEquals(5, before.toSet().intersect(race.board("eli").toSet()).size)
        assertEquals(3, race.offer("ana").size, "a challenge of 3 pulls offers 3 cards")
        assertEquals(race.offer("ana"), race.offer("ben"), "teammates draw the same cards")
        assertTrue(race.offer("cem").isEmpty(), "other teams never see the draw")

        val refused = race.act("ana", "attempt", mapOf("challenge" to race.board("ana").first()), ne)
        assertIs<StepResult.Rejected>(refused)
        assertContains(refused.reason, "already unlocked")
    }

    @Test
    fun `a challenge can only be completed inside the zone it was started in`() {
        val race = play()
        race.act("ana", "attempt", mapOf("challenge" to race.board("ana").first()), ne)
        assertIs<StepResult.Rejected>(race.act("ana", "complete"))
        assertIs<StepResult.Rejected>(race.act("ana", "complete", at = nw))
        assertEquals(StepResult.Accepted, race.act("ana", "complete", at = ne))
        assertIs<StepResult.Rejected>(race.act("ben", "complete", at = ne), "the claim is already waiting")
        assertEquals(emptySet(), race.actionNames("ana") - setOf("enter", "protect", "claim_withdraw"))
    }

    @Test
    fun `a claim nobody objects to is accepted when its window closes`() {
        val race = play()
        race.act("ana", "attempt", mapOf("challenge" to race.board("ana").first()), ne)
        race.act("ana", "complete", at = ne)
        assertEquals(0, race.unlocked("red"))
        race.advance(11 * minute)
        assertEquals(1, race.unlocked("red"))
    }

    @Test
    fun `a rejected claim ends the attempt and gains nothing`() {
        val race = play()
        val id = race.board("ana").first()
        race.act("ana", "attempt", mapOf("challenge" to id), ne)
        race.act("ana", "complete", at = ne)
        val claim = race.openClaim("cem")
        race.act("cem", "claim_dispute", mapOf("claim" to claim))
        listOf("cem", "dia", "eli").forEach { race.act(it, "claim_vote", mapOf("claim" to claim, "accept" to false)) }
        assertEquals(0, race.unlocked("red"))
        assertContains(race.board("ana"), id, "the challenge stays on the board")
        assertEquals(StepResult.Accepted, race.act("ana", "attempt", mapOf("challenge" to id), ne), "no waiting after a rejection")
    }

    @Test
    fun `a withdrawn claim ends the attempt`() {
        val race = play()
        val id = race.board("ana").first()
        race.act("ana", "attempt", mapOf("challenge" to id), ne)
        race.act("ana", "complete", at = ne)
        assertEquals(StepResult.Accepted, race.act("ben", "claim_withdraw", mapOf("claim" to race.openClaim("cem"))))
        assertNotNull(race.button("ana", "attempt"), "the board offers attempts again")
        assertEquals(StepResult.Accepted, race.act("ana", "attempt", mapOf("challenge" to id), ne))
    }

    @Test
    fun `bailing costs nothing and failing makes the team wait`() {
        val race = play()
        val first = race.board("ana").first()
        race.act("ana", "attempt", mapOf("challenge" to first), ne)
        assertEquals(StepResult.Accepted, race.act("ben", "bail"))
        assertEquals(StepResult.Accepted, race.act("ana", "attempt", mapOf("challenge" to first), ne), "bail has no penalty")

        assertEquals(StepResult.Accepted, race.act("ana", "fail"))
        val early = race.act("ana", "attempt", mapOf("challenge" to first), ne)
        assertIs<StepResult.Rejected>(early)
        assertContains(early.reason, "wait")
        assertFalse("attempt" in race.actionNames("ben"), "the board offers no attempt during the wait")
        assertTrue(race.timerLabels("ana").any { "attempt again" in it }, "a timer shows when the wait is over")

        race.advance(9 * minute)
        assertIs<StepResult.Rejected>(race.act("ana", "attempt", mapOf("challenge" to first), ne))
        assertEquals(StepResult.Accepted, race.act("cem", "attempt", mapOf("challenge" to first), ne), "only the failing team waits")
        race.advance(2 * minute)
        assertEquals(StepResult.Accepted, race.act("ana", "attempt", mapOf("challenge" to first), ne))
    }

    @Test
    fun `the team that completes a challenge may clear another one, but not a protected one`() {
        val race = play()
        race.completeChallenge("ana", ne)
        assertTrue(race.button("ana", "skip_clear") != null && race.button("ana", "clear") != null)

        val board = race.board("ana")
        val shielded = board[0]
        val loose = board[1]
        assertEquals(StepResult.Accepted, race.act("cem", "protect", mapOf("challenge" to shielded)))
        val refused = race.act("ana", "clear", mapOf("challenge" to shielded))
        assertIs<StepResult.Rejected>(refused)
        assertContains(refused.reason, "Blue protects")
        assertNull(race.button("ana", "clear", "challenge", shielded), "the view offers no clear for a protected challenge")
        assertIs<StepResult.Rejected>(race.act("ana", "clear", mapOf("challenge" to "nope")))

        assertEquals(StepResult.Accepted, race.act("ben", "clear", mapOf("challenge" to loose)))
        assertFalse(loose in race.board("ana"))
        assertEquals(6, race.board("ana").size)
        assertIs<StepResult.Rejected>(race.act("ana", "clear", mapOf("challenge" to board[2])), "one clear per completed challenge")
        assertFalse("skip_clear" in race.actionNames("ana"))
    }

    @Test
    fun `a protection moves with the team and can be dropped`() {
        val race = play()
        val board = race.board("ana")
        race.act("cem", "protect", mapOf("challenge" to board[0]))
        race.act("cem", "protect", mapOf("challenge" to board[1]))
        race.completeChallenge("ana", ne, board[2])
        assertEquals(StepResult.Accepted, race.act("ana", "clear", mapOf("challenge" to board[0])), "the first protection moved away")

        race.act("cem", "protect", mapOf("challenge" to ""))
        race.completeChallenge("ana", nw, board[1])
        assertEquals(StepResult.Accepted, race.act("ana", "clear", mapOf("challenge" to board[3])))
    }

    @Test
    fun `a challenge in the finish zone opens the way to the finish and arriving wins`() {
        val race = play(mapOf("finish_zone" to "ne"))
        assertIs<StepResult.Rejected>(race.act("ana", "arrive", at = se), "no finish-zone challenge yet")
        race.completeChallenge("ana", ne)
        assertContains(race.feed("cem").last { "finish" in it.lowercase() }, "Red")
        assertNotNull(race.button("ben", "arrive"))
        assertNull(race.button("cem", "arrive"))

        assertIs<StepResult.Rejected>(race.act("ben", "arrive"))
        val far = race.act("ben", "arrive", at = ne)
        assertIs<StepResult.Rejected>(far)
        assertContains(far.reason, "from the finish")
        assertIs<StepResult.Rejected>(race.act("cem", "arrive", at = se), "blue did not do the finish zone challenge")

        assertEquals(StepResult.Accepted, race.act("ben", "arrive", at = se))
        assertEquals("finished", race.table.view("cem")["phase"].text)
        assertEquals("red", race.winner())
        assertIs<StepResult.Rejected>(race.act("cem", "arrive", at = se), "the race is over")
    }

    @Test
    fun `a challenge outside the finish zone does not make a team finish ready`() {
        val race = play()
        race.completeChallenge("ana", ne)
        assertIs<StepResult.Rejected>(race.act("ana", "arrive", at = se))
        assertNull(race.button("ana", "arrive"))
    }

    @Test
    fun `when time runs out the team with the most unlocked zones wins`() {
        val race = play(mapOf("duration_ms" to 3 * hour))
        race.completeChallenge("ana", ne)
        race.act("ana", "enter", mapOf("zone" to "nw"), nw)
        race.completeChallenge("ana", nw)
        race.completeChallenge("cem", sw)
        val open = race.board("cem").first()
        race.advance(3 * hour)
        assertEquals("finished", race.table.view("eli")["phase"].text)
        assertEquals("red", race.winner())
        assertIs<StepResult.Rejected>(race.act("eli", "attempt", mapOf("challenge" to open), sw), "nothing happens after the end")
    }

    @Test
    fun `equal numbers of unlocked zones leave nobody the winner`() {
        val race = play(mapOf("duration_ms" to 3 * hour))
        race.completeChallenge("ana", ne)
        race.completeChallenge("cem", sw)
        race.advance(3 * hour)
        assertEquals("finished", race.table.view("ana")["phase"].text)
        assertNull(race.winner())
        assertEquals(1, race.table.publicHashes().size)
    }

    @Test
    fun `the view offers every player buttons for what their team can do`() {
        val race = play()
        assertEquals(setOf("attempt", "protect", "enter"), race.actionNames("ana"))
        race.act("ana", "attempt", mapOf("challenge" to race.board("ana").first()), ne)
        assertEquals(setOf("complete", "bail", "fail", "protect", "enter"), race.actionNames("ben"))
        assertEquals(true, race.button("cem", "attempt")?.get("needs_location")?.bool)
    }

    @Test
    fun `the built-in decks hold the sheet's challenges`() {
        val source = GamesLua.sources.getValue("race/challenges")
        val brisbane = source.substringAfter("local brisbane")
        val ids =
            Regex("""\{ id = "(\w+)", kind = "challenge", cards = (\d)""")
                .findAll(brisbane)
                .map {
                    it.groupValues[1] to
                        it.groupValues[2].toInt()
                }.toList()
        assertEquals(31, ids.size, "the sheet lists 31 challenges")
        assertEquals(ids.size, ids.map { it.first }.toSet().size, "ids are unique")
        assertEquals(setOf(1, 2, 3, 4, 5), ids.map { it.second }.toSet())
        val general = source.substringBefore("local brisbane")
        assertTrue(Regex("""id = "(\w+)"""").findAll(general).count() >= 30)
    }

    @Test
    fun `a game can use the Brisbane deck`() {
        val race = play(mapOf("deck" to "brisbane", "challenges" to emptyList<Any>()))
        val cards =
            race.table
                .view("ana")["widgets"]
                .table
                ?.items
                .orEmpty()
                .mapNotNull { it.table }
                .filter { it["type"].text == "card" }
        assertEquals(6, cards.size)
        val source = GamesLua.sources.getValue("race/challenges").substringAfter("local brisbane")
        cards.forEach { assertContains(source, "title = \"${it["title"].text}\"") }
    }
}
