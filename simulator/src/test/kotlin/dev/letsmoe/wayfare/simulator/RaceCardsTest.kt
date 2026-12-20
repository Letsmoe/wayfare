package dev.letsmoe.wayfare.simulator

import dev.letsmoe.wayfare.engine.StepResult
import dev.letsmoe.wayfare.engine.bool
import dev.letsmoe.wayfare.engine.table
import dev.letsmoe.wayfare.engine.text
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The cards of Race: card pulls, the hand, recycling, playing, stealing and countering. */
class RaceCardsTest {
    private val minute = RaceParams.MINUTE
    private val ne = RaceParams.ne
    private val nw = RaceParams.nw

    private val magpie = "Swooping Magpie"
    private val reverse = "Curse Reverse"
    private val unlockNorth = "Unlock (north of the river)"
    private val catchUp = "Catch-up unlock"

    private var game: RaceGame? = null

    private val ids =
        mapOf(
            "Unlock (north of the river)" to "unlock_north",
            "Catch-up unlock" to "catchup",
            "Curse Reverse" to "reverse",
            "Double" to "double",
            "Reroll" to "reroll",
            "Golden CityCat" to "golden_citycat",
            "Bridge Closed" to "bridge_closed",
            "Swooping Magpie" to "swooping_magpie",
            "Bin Chicken" to "bin_chicken",
            "Forgetful" to "forgetful",
            "Bounty Hunter" to "bounty_hunter",
            "Magic Mirror" to "magic_mirror",
            "Hidden Funnel" to "hidden_funnel",
            "Apprentice" to "apprentice",
            "Forbidden Quest" to "forbidden_quest",
            "Divine Quest" to "divine_quest",
            "Bird Guide" to "bird_guide",
            "Thumb War" to "thumb_war",
        )

    /** A game in which every team starts with the cards of these titles in hand. */
    private fun play(
        vararg cards: String,
        extra: Map<String, Any?> = emptyMap(),
    ): RaceGame = RaceGame(mapOf("start_cards" to cards.map { ids.getValue(it) }) + extra).also { game = it }

    @AfterTest
    fun close() {
        game?.close()
    }

    /** Lets a curse's two minute window pass. */
    private fun RaceGame.window() = advance(2 * minute + 1_000)

    @Test
    fun `a challenge pays card pulls and the team keeps exactly one`() {
        val race = play()
        race.completeChallenge("ana", ne)
        val offer = race.offer("ana")
        assertEquals(3, offer.size)
        assertEquals(emptyList(), race.hand("ana"), "the pulls wait in an offer, not in the hand")

        assertIs<StepResult.Rejected>(race.teamAct("ana", "keep", mapOf("cards" to offer.take(2))), "only one may be kept")
        assertIs<StepResult.Rejected>(race.teamAct("ana", "keep", mapOf("cards" to emptyList<String>())))
        assertEquals(StepResult.Accepted, race.teamAct("ben", "keep", mapOf("cards" to listOf(offer[1]))))

        assertEquals(emptyList(), race.offer("ana"))
        assertEquals(1, race.hand("ana").size)
        assertEquals(race.hand("ana"), race.hand("ben"), "the whole team holds the same hand")
        assertEquals(emptyList(), race.hand("cem"), "other teams see nothing of it")
        assertEquals(1, race.table.publicHashes().size)
    }

    @Test
    fun `a team over the hand limit has to name cards to discard when it keeps one`() {
        val race = play(unlockNorth, extra = mapOf("hand_limit" to 1))
        race.completeChallenge("ana", ne)
        val offer = race.offer("ana")
        val old = race.hand("ana").single()

        val refused = race.teamAct("ana", "keep", mapOf("cards" to listOf(offer[0])))
        assertIs<StepResult.Rejected>(refused)
        assertContains(refused.reason, "at most 1")
        assertEquals(StepResult.Accepted, race.teamAct("ana", "keep", mapOf("cards" to listOf(offer[0]), "drop" to listOf(old.first))))
        val hand = race.hand("ben")
        assertEquals(1, hand.size)
        assertEquals(offer[0], hand.single().first)

        assertEquals(StepResult.Accepted, race.teamAct("ana", "discard", mapOf("cards" to listOf(offer[0]))))
        assertEquals(emptyList(), race.hand("ana"))
        assertIs<StepResult.Rejected>(race.teamAct("ana", "discard", mapOf("cards" to listOf("c99"))))
    }

    @Test
    fun `the keep button asks for cards to drop only when the hand is full`() {
        val race = play(unlockNorth, extra = mapOf("hand_limit" to 1))
        race.completeChallenge("ana", ne)
        val keep = race.button("ana", "keep")
        assertNotNull(keep)
        assertEquals(
            listOf("drop"),
            keep["fields"]
                .table
                ?.items
                .orEmpty()
                .mapNotNull { it.table?.get("name")?.text },
        )
    }

    @Test
    fun `recycling the cost in cards unlocks the zone instead of a challenge`() {
        val race = play(unlockNorth, catchUp)
        val uids = race.hand("ana").map { it.first }
        assertIs<StepResult.Rejected>(race.teamAct("ana", "recycle", mapOf("cards" to uids.take(1))), "the cost is two cards")
        assertEquals(StepResult.Accepted, race.teamAct("ana", "recycle", mapOf("cards" to uids)))
        assertEquals(0, race.unlocked("red"), "nothing is public until the phone publishes it")

        assertEquals(listOf<StepResult>(StepResult.Accepted), race.automate("ana", ne))
        assertEquals(1, race.unlocked("red"))
        assertEquals(emptyList(), race.hand("ben"), "the cards are gone from the whole team's hand")
        assertEquals(emptyList(), race.automate("ben", ne), "a teammate has nothing left to publish")
        assertIs<StepResult.Rejected>(race.teamAct("ana", "recycle", mapOf("cards" to uids)), "already unlocked, and no cards")
    }

    @Test
    fun `the view offers recycling in a locked zone when the team has enough cards`() {
        val race = play(unlockNorth, catchUp)
        assertNotNull(race.button("ana", "recycle"))
        assertNotNull(race.button("cem", "recycle"))
        race.completeChallenge("ana", ne)
        assertNull(race.button("ana", "recycle"), "nothing to recycle in an unlocked zone")
    }

    @Test
    fun `a team without enough cards is not offered recycling`() {
        val race = play(unlockNorth)
        assertNull(race.button("ana", "recycle"))
    }

    @Test
    fun `Unlock opens the current zone and Catch-up needs another team to have it`() {
        val race = play(unlockNorth, catchUp)
        val uid = race.hand("cem").first { it.second == catchUp }.first
        assertIs<StepResult.Rejected>(race.teamAct("cem", "use", mapOf("uid" to uid)), "nobody has unlocked this zone yet")

        assertEquals(StepResult.Accepted, race.play("ana", unlockNorth))
        assertEquals(1, race.unlocked("red"))
        assertEquals(listOf(catchUp), race.hand("ben").map { it.second })

        assertEquals(StepResult.Accepted, race.play("cem", catchUp))
        assertEquals(1, race.unlocked("blue"))
    }

    @Test
    fun `Swooping Magpie moves a card from the target team to the caster after two minutes`() {
        val race = play(magpie, reverse)
        assertEquals(StepResult.Accepted, race.play("ana", magpie, mapOf("target" to "blue")))
        assertEquals(listOf(reverse), race.hand("ben").map { it.second }, "the played card leaves the hand")
        assertEquals(2, race.hand("cem").size, "nothing happens during the window")
        assertTrue(race.cardTitles("cem").any { "Swooping Magpie" in it }, "the target sees the curse coming")

        race.window()
        val steal = race.automate("cem", ne)
        assertEquals(listOf<StepResult>(StepResult.Accepted), steal)
        assertEquals(1, race.hand("cem").size, "blue lost a card")
        assertEquals(race.hand("cem"), race.hand("dia"))
        assertEquals(2, race.hand("ana").size, "red gained it")
        assertEquals(race.hand("ana"), race.hand("ben"))
        assertEquals(emptyList(), race.automate("dia", ne), "the hand-over is published once")
        assertContains(race.feed("eli").last(), "hands")
        assertEquals(1, race.table.publicHashes().size)
    }

    @Test
    fun `Bin Chicken steals the card the caster names, Forgetful makes the target discard`() {
        val race = play("Bin Chicken", reverse, catchUp, "Forgetful")
        assertEquals(StepResult.Accepted, race.play("ana", "Bin Chicken", mapOf("target" to "blue", "kind" to "reverse")))
        race.window()
        race.automate("cem", ne)
        assertEquals(listOf(catchUp, reverse, reverse, "Forgetful").sorted(), race.handTitles("ana"))
        assertEquals(listOf(catchUp, "Bin Chicken", "Forgetful").sorted(), race.handTitles("cem"))

        assertEquals(StepResult.Accepted, race.play("ana", "Forgetful", mapOf("target" to "blue")))
        race.window()
        assertEquals(2, race.handTitles("cem").size)
        assertEquals(race.handTitles("cem"), race.handTitles("dia"))
        assertEquals(emptyList(), race.automate("cem", ne), "a discard needs no hand-over")
    }

    @Test
    fun `a Curse Reverse cancels a curse and the target keeps its cards`() {
        val race = play(magpie, reverse)
        race.play("ana", magpie, mapOf("target" to "blue"))
        assertNotNull(race.button("cem", "use", "incoming", race.incomingId("cem")))
        assertEquals(emptyList(), race.incomingIds("eli"), "only the target may answer")

        assertEquals(StepResult.Accepted, race.play("cem", reverse, mapOf("incoming" to race.incomingId("cem"), "to" to "")))
        race.window()
        race.window()
        assertContains(race.feed("eli").joinToString("\n"), "cancelled")
        assertEquals(listOf(magpie), race.hand("cem").map { it.second }, "blue only lost the reverse it played")
        assertEquals(listOf(reverse), race.hand("ana").map { it.second })
        assertEquals(emptyList(), race.automate("cem", ne), "no steal happened")
    }

    @Test
    fun `the caster can answer a reverse with another and the curse goes through`() {
        val race = play(magpie, reverse)
        race.play("ana", magpie, mapOf("target" to "blue"))
        race.play("cem", reverse, mapOf("incoming" to race.incomingId("cem"), "to" to ""))
        assertEquals(StepResult.Accepted, race.play("ana", reverse, mapOf("incoming" to race.incomingId("ana"))))
        assertContains(race.feed("eli").joinToString("\n"), "goes through")

        assertEquals(listOf<StepResult>(StepResult.Accepted), race.automate("cem", ne))
        assertEquals(listOf(magpie), race.handTitles("ana"), "the steal took the card blue had left")
        assertEquals(emptyList(), race.hand("cem"))
    }

    @Test
    fun `a Curse Reverse can pass a curse on to a third team`() {
        val race = play(magpie, reverse)
        race.play("ana", magpie, mapOf("target" to "blue"))
        race.play("cem", reverse, mapOf("incoming" to race.incomingId("cem"), "to" to "green"))
        race.window()
        assertContains(race.feed("eli").joinToString("\n"), "passed on to Green")
        assertTrue(race.cardTitles("eli").any { "Swooping Magpie" in it }, "green now sees the curse coming")
        assertEquals(listOf(magpie), race.hand("cem").map { it.second }, "blue is out of it")

        race.window()
        assertEquals(listOf<StepResult>(StepResult.Accepted), race.automate("eli", ne))
        assertEquals(1, race.hand("eli").size)
        assertEquals(2, race.hand("ana").size, "red still gets the card, from green")
    }

    @Test
    fun `Golden CityCat cannot be countered and shows at once`() {
        val race = play("Golden CityCat", reverse)
        assertEquals(StepResult.Accepted, race.play("ana", "Golden CityCat", mapOf("target" to "blue", "note" to "the 5.15 ferry")))
        assertTrue("Golden CityCat" in race.cardTitles("cem"))
        assertEquals(emptyList(), race.incomingIds("cem"), "there is nothing to answer")
        assertNotNull(race.button("cem", "effect_done"))
    }

    @Test
    fun `Bridge Closed shows a timer and ends by itself`() {
        val race = play("Bridge Closed")
        race.play("ana", "Bridge Closed", mapOf("target" to "blue", "note" to "Story Bridge"))
        assertFalse("Bridge Closed" in race.cardTitles("cem"), "not yet: the window is open")
        race.window()
        assertTrue("Bridge Closed" in race.cardTitles("cem"))
        assertTrue(race.timerLabels("cem").any { "Bridge Closed ends in" in it })
        race.advance(31 * minute)
        assertFalse("Bridge Closed" in race.cardTitles("cem"))
    }

    @Test
    fun `Bird Guide keeps the target from attempting until it has filmed a bird`() {
        val race = play("Bird Guide")
        assertEquals(StepResult.Accepted, race.play("ana", "Bird Guide", mapOf("target" to "blue", "seconds" to 40)))
        race.window()
        val id = race.board("cem").first()
        val refused = race.act("cem", "attempt", mapOf("challenge" to id), ne)
        assertIs<StepResult.Rejected>(refused)
        assertContains(refused.reason, "bird")
        assertNull(race.button("dia", "attempt"))
        assertEquals(StepResult.Accepted, race.act("dia", "bird_done"))
        assertEquals(StepResult.Accepted, race.act("cem", "attempt", mapOf("challenge" to id), ne))
    }

    @Test
    fun `a Thumb War stops the other teams until someone guesses right`() {
        val race = play("Thumb War")
        assertEquals(StepResult.Accepted, race.play("ana", "Thumb War"))
        race.window()
        val id = race.board("cem").first()
        assertIs<StepResult.Rejected>(race.act("cem", "attempt", mapOf("challenge" to id), ne))
        assertIs<StepResult.Rejected>(race.act("eli", "attempt", mapOf("challenge" to id), ne))
        assertEquals(StepResult.Accepted, race.act("ana", "attempt", mapOf("challenge" to id), ne), "the caster is free")

        val end = race.button("eli", "thumb_war_done")
        assertNotNull(end)
        assertEquals(StepResult.Accepted, race.act("eli", "thumb_war_done", mapOf("effect" to end["args"].table!!["effect"].text)))
        assertEquals(StepResult.Accepted, race.act("cem", "attempt", mapOf("challenge" to id), ne))
    }

    @Test
    fun `Forbidden Quest keeps the target from one challenge`() {
        val race = play("Forbidden Quest")
        val (first, second) = race.board("ana")
        assertEquals(StepResult.Accepted, race.play("ana", "Forbidden Quest", mapOf("target" to "blue", "challenge" to first)))
        race.window()
        assertNull(race.button("cem", "attempt", "challenge", first))
        assertNotNull(race.button("cem", "attempt", "challenge", second))
        assertIs<StepResult.Rejected>(race.act("cem", "attempt", mapOf("challenge" to first), ne))
        assertEquals(StepResult.Accepted, race.act("eli", "attempt", mapOf("challenge" to first), ne))
        assertEquals(StepResult.Accepted, race.act("cem", "attempt", mapOf("challenge" to second), ne))
    }

    @Test
    fun `Reroll swaps the chosen challenges and Divine Quest swaps one from the deck`() {
        val race = play("Reroll", "Divine Quest")
        val before = race.board("ana")
        assertEquals(
            StepResult.Accepted,
            race.play(
                "ana",
                "Reroll",
                mapOf(
                    "replace1" to before[0],
                    "replace2" to before[1],
                    "replace3" to "",
                ),
            ),
        )
        val after = race.board("ana")
        assertEquals(6, after.size)
        assertFalse(before[0] in after || before[1] in after)
        assertEquals(before.drop(2), after.take(4))

        assertEquals(StepResult.Accepted, race.play("ana", "Divine Quest"))
        val take = race.button("ana", "divine")!!["args"].table!!["take"].text!!
        assertIs<StepResult.Rejected>(race.act("ana", "divine", mapOf("take" to "q99", "replace" to after[0])))
        assertEquals(StepResult.Accepted, race.act("ben", "divine", mapOf("take" to take, "replace" to after[0])))
        assertEquals(take, race.board("cem").first { it == take })
        assertFalse(after[0] in race.board("cem"))
        assertNull(race.button("ana", "divine"), "the choice is made")
    }

    @Test
    fun `Double doubles the pulls only in a zone whose name ends in a vowel`() {
        val zones = Berlin.districts.map { if (it["id"] == "ne") it + ("name" to "Mitte") else it }
        val race = play("Double", "Double", extra = mapOf("zones" to zones, "hand_limit" to 5))
        assertEquals(StepResult.Accepted, race.play("ana", "Double"))
        race.completeChallenge("ana", ne)
        assertEquals(6, race.offer("ana").size, "Mitte ends in a vowel")
        race.teamAct("ana", "keep", mapOf("cards" to listOf(race.offer("ana").first())))

        assertEquals(StepResult.Accepted, race.play("ana", "Double"))
        race.completeChallenge("ana", nw)
        assertEquals(3, race.offer("ana").size, "Northwest does not")
    }

    @Test
    fun `Hidden Funnel sends the next reward to the caster`() {
        val race = play("Hidden Funnel")
        race.play("ana", "Hidden Funnel", mapOf("target" to "blue"))
        race.window()
        race.completeChallenge("cem", ne)
        assertEquals(1, race.unlocked("blue"), "blue still unlocks the zone")
        assertEquals(emptyList(), race.offer("cem"))
        assertEquals(3, race.offer("ana").size)
    }

    @Test
    fun `Magic Mirror unlocks the zone for the caster too, with the same reward`() {
        val race = play("Magic Mirror")
        race.play("ana", "Magic Mirror", mapOf("target" to "blue"))
        race.window()
        race.completeChallenge("cem", ne)
        assertEquals(1, race.unlocked("blue"))
        assertEquals(1, race.unlocked("red"))
        assertEquals(3, race.offer("cem").size)
        assertEquals(3, race.offer("ana").size)
    }

    @Test
    fun `Apprentice lets the caster redo the next completed challenge anywhere`() {
        val race = play("Apprentice")
        race.play("ana", "Apprentice", mapOf("target" to "blue"))
        race.window()
        val done = race.completeChallenge("cem", ne)

        val redo = race.buttons("ana").firstOrNull { it["args"].table?.get("apprentice")?.bool == true }
        assertNotNull(redo)
        assertEquals(done, redo["args"].table!!["challenge"].text)
        assertEquals(StepResult.Accepted, race.act("ana", "attempt", mapOf("challenge" to done, "apprentice" to true), nw))
        assertEquals(StepResult.Accepted, race.act("ana", "complete", mapOf("photo" to mapOf("thumb" to "AAAA")), nw))
        race.acceptClaim(listOf("cem", "eli"))
        assertEquals(3, race.offer("ana").size)
        assertEquals(0, race.unlocked("red"), "the redo pays pulls but does not unlock a zone")
        assertNull(race.buttons("ana").firstOrNull { it["args"].table?.get("apprentice")?.bool == true }, "the redo is one-off")
    }

    @Test
    fun `Bounty Hunter takes the whole hand once the photo is accepted`() {
        val race = play("Bounty Hunter", catchUp)
        race.play("ana", "Bounty Hunter", mapOf("target" to "blue"))
        race.window()
        val bounty = race.button("ben", "bounty_claim")
        assertNotNull(bounty)
        assertEquals(
            StepResult.Accepted,
            race.act("ben", "bounty_claim", mapOf("effect" to bounty["args"].table!!["effect"].text, "photo" to mapOf("thumb" to "AAAA"))),
        )
        race.acceptClaim(listOf("cem", "eli"))
        assertEquals(1, race.unlocked("red"), "the caster's zone is unlocked")
        assertEquals(listOf<StepResult>(StepResult.Accepted), race.automate("cem", ne))
        assertEquals(emptyList(), race.hand("dia"))
        assertEquals(listOf(catchUp, "Bounty Hunter", catchUp).sorted(), race.handTitles("ana"))
    }

    @Test
    fun `a card whose play the log refuses comes back to the hand`() {
        val race = play(unlockNorth)
        val uid = race.hand("ana").single().first
        assertEquals(StepResult.Accepted, race.teamAct("ana", "use", mapOf("uid" to uid)))
        assertNull(race.button("ana", "use"), "a card on its way cannot be played twice")

        // Before the phone publishes it, the team unlocks the zone another way.
        race.completeChallenge("ana", ne)
        assertIs<StepResult.Rejected>(race.automate("ana", ne).first())
        race.advance(6 * minute)
        race.act("ben", "skip_clear")
        assertNotNull(race.button("ana", "use"), "the card is playable again after five minutes")
        assertEquals(emptyList(), race.automate("ana", ne), "and nothing is waiting to be published")
    }
}
