package dev.letsmoe.wayfare.simulator

import dev.letsmoe.wayfare.engine.GeoPoint
import dev.letsmoe.wayfare.engine.StepResult
import dev.letsmoe.wayfare.engine.Value
import dev.letsmoe.wayfare.engine.long
import dev.letsmoe.wayfare.engine.table
import dev.letsmoe.wayfare.engine.text
import dev.letsmoe.wayfare.engine.valueOf
import dev.letsmoe.wayfare.games.BuiltInGames
import kotlin.test.assertEquals

/** The parameters of a Race game on the four Berlin test districts, with ten known challenges. */
internal object RaceParams {
    const val MINUTE = 60_000L
    const val HOUR = 60 * MINUTE

    // The four districts: Alexanderplatz is in "ne", Hackescher Markt in "nw", Potsdamer Platz in "sw", Ostkreuz in "se".
    val ne = Berlin.alexanderplatz
    val nw = Berlin.hackescherMarkt
    val sw = Berlin.potsdamerPlatz
    val se = Berlin.ostkreuz

    fun challenges(cards: Int = 3) =
        (1..10).map { mapOf("id" to "q$it", "title" to "Quest $it", "text" to "Do quest $it.", "cards" to cards) }

    fun point(at: GeoPoint) = mapOf("lat" to at.latE6, "lon" to at.lonE6)

    fun of(extra: Map<String, Any?> = emptyMap()): Value.Table =
        valueOf(
            mapOf(
                "zones" to Berlin.districts,
                "finish_zone" to "se",
                "finish" to point(se) + mapOf("radius_m" to 300, "name" to "Ostkreuz"),
                "start" to point(ne) + mapOf("name" to "Alexanderplatz"),
                "geo_scale" to Berlin.GEO_SCALE,
                "duration_ms" to 10 * HOUR,
                "challenges" to challenges(),
            ) + extra,
        ) as Value.Table
}

/**
 * Three teams around one table (Red: ana and ben, Blue: cem and dia, Green: eli), with helpers that
 * read what a player sees: the board, the hand, the offers of a card pull and the feed.
 */
internal class RaceGame(
    extra: Map<String, Any?> = emptyMap(),
) : AutoCloseable {
    val table =
        Table(
            BuiltInGames.definition(BuiltInGames.race, RaceParams.of(extra)),
            teams = listOf("red" to "Red", "blue" to "Blue", "green" to "Green"),
            players = mapOf("ana" to "red", "ben" to "red", "cem" to "blue", "dia" to "blue", "eli" to "green"),
        )

    init {
        assertEquals(StepResult.Accepted, table.start())
    }

    private val teamOf = mapOf("ana" to "red", "ben" to "red", "cem" to "blue", "dia" to "blue", "eli" to "green")

    fun act(
        player: String,
        name: String,
        args: Map<String, Any?> = emptyMap(),
        at: GeoPoint? = null,
    ) = table.act(player, name, args, at)

    fun teamAct(
        player: String,
        name: String,
        args: Map<String, Any?> = emptyMap(),
    ) = table.teamAct(player, name, args)

    fun advance(millis: Long) = table.advance(millis)

    /** Runs the phone's automatic actions at a position and returns how each was judged. */
    fun automate(
        player: String,
        at: GeoPoint,
    ): List<StepResult> = table.automate(player, at)

    private fun widgets(player: String): List<Value.Table> =
        table
            .view(player)["widgets"]
            .table
            ?.items
            .orEmpty()
            .mapNotNull { it.table }

    private fun items(
        widget: Value.Table?,
        key: String,
    ): List<Value.Table> =
        widget
            ?.get(key)
            ?.table
            ?.items
            .orEmpty()
            .mapNotNull { it.table }

    /** Every button the player can press: plain buttons and the buttons on their cards. */
    fun buttons(player: String): List<Value.Table> =
        widgets(player).flatMap { widget ->
            when (widget["type"].text) {
                "actions" -> items(widget, "actions")
                "hand" -> items(widget, "cards").flatMap { items(it, "actions") }
                else -> emptyList()
            }
        }

    fun actionNames(player: String): Set<String> = buttons(player).mapNotNull { it["action"].text }.toSet()

    /** The first button of this action, optionally the one whose preset arguments hold [arg] = [value]. */
    fun button(
        player: String,
        action: String,
        arg: String? = null,
        value: String? = null,
    ): Value.Table? =
        buttons(player).firstOrNull { button ->
            button["action"].text == action && (arg == null || button["args"].table?.get(arg)?.text == value)
        }

    /** The challenge ids on the board, in board order. */
    fun board(player: String): List<String> =
        widgets(player).mapNotNull { it["title"].text }.filter { it.startsWith("Quest ") }.map { "q" + it.removePrefix("Quest ") }

    /** The cards of the hand as (uid, title). */
    fun hand(
        player: String,
        title: String = "Your hand",
    ): List<Pair<String, String>> =
        widgets(player)
            .filter { it["type"].text == "hand" && it["title"].text == title }
            .flatMap { items(it, "cards") }
            .map { it["uid"].text.orEmpty() to it["title"].text.orEmpty() }

    fun handTitles(player: String): List<String> = hand(player).map { it.second }.sorted()

    /** The uids offered by an open card pull. */
    fun offer(player: String): List<String> =
        widgets(player)
            .filter { it["type"].text == "hand" && it["title"].text.orEmpty().startsWith("Keep ") }
            .flatMap { items(it, "cards") }
            .mapNotNull { it["uid"].text }

    /** The curse or steal a Curse Reverse could answer, from the button that offers it. */
    fun incomingId(player: String): String = incomingIds(player).first()

    /** The curses and steals this player could answer with a Curse Reverse. */
    fun incomingIds(player: String): List<String> =
        buttons(player).filter { it["action"].text == "use" }.mapNotNull { it["args"].table?.get("incoming")?.text }

    fun cardTitles(player: String): List<String> = widgets(player).filter { it["type"].text == "card" }.mapNotNull { it["title"].text }

    fun timerLabels(player: String): List<String> = widgets(player).filter { it["type"].text == "timer" }.mapNotNull { it["label"].text }

    fun feed(player: String = "ana"): List<String> =
        table
            .view(player)["feed"]
            .table
            ?.items
            .orEmpty()
            .mapNotNull { it.table?.get("text")?.text }

    fun zoneLabel(
        zone: String,
        player: String = "ana",
    ): String =
        widgets(player)
            .first { it["type"].text == "map" }
            .let { items(it, "zones") }
            .first { it["id"].text == "zone:$zone" }["label"]
            .text
            .orEmpty()

    fun zoneTone(
        zone: String,
        player: String = "ana",
    ): String =
        widgets(player)
            .first { it["type"].text == "map" }
            .let { items(it, "zones") }
            .first { it["id"].text == "zone:$zone" }["tone"]
            .text
            .orEmpty()

    /** How many zones a team has unlocked, from the scoreboard. */
    fun unlocked(team: String): Long =
        widgets("ana")
            .first { it["type"].text == "scoreboard" }
            .let { items(it, "rows") }
            .first { it["team"].text == team }["score"]
            .long ?: 0

    fun winner(): String? =
        table
            .view("ana")["result"]
            .table
            ?.get("winner")
            ?.text

    fun openClaim(player: String): String =
        widgets(player)
            .first { it["type"].text == "claims" }
            .let { items(it, "items") }
            .first { it["status"].text == "open" }["id"]
            .text!!

    /** [judges] each accept the open claim, one player per team. */
    fun acceptClaim(judges: List<String>) {
        val claim = openClaim(judges.first())
        judges.forEach { assertEquals(StepResult.Accepted, act(it, "claim_accept", mapOf("claim" to claim))) }
    }

    /** The players of the teams other than [player]'s, one per team, to judge a claim. */
    fun judgesOf(player: String): List<String> = listOf("ana", "cem", "eli").filter { teamOf.getValue(it) != teamOf.getValue(player) }

    /** [by] attempts the board challenge [id] at [at] and completes it; the other teams accept. */
    fun completeChallenge(
        by: String,
        at: GeoPoint,
        id: String = board(by).first(),
    ): String {
        assertEquals(StepResult.Accepted, act(by, "attempt", mapOf("challenge" to id), at))
        assertEquals(StepResult.Accepted, act(by, "complete", mapOf("photo" to mapOf("thumb" to "AAAA")), at))
        acceptClaim(judgesOf(by))
        return id
    }

    /** Plays the card titled [title] from [player]'s hand, and lets the phone publish it. */
    fun play(
        player: String,
        title: String,
        args: Map<String, Any?> = emptyMap(),
        at: GeoPoint = RaceParams.ne,
    ): StepResult {
        val uid = hand(player).first { it.second == title }.first
        val queued = teamAct(player, "use", mapOf("uid" to uid) + args)
        if (queued != StepResult.Accepted) return queued
        return automate(player, at).first()
    }

    override fun close() {
        table.devices.values.forEach { assertEquals(emptyList(), it.fold.diagnostics, "script failures on ${it.player}") }
        table.close()
    }
}
