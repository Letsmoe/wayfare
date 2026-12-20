package dev.letsmoe.wayfare.simulator

import dev.letsmoe.wayfare.engine.GeoPoint
import dev.letsmoe.wayfare.engine.Value
import dev.letsmoe.wayfare.engine.bool
import dev.letsmoe.wayfare.engine.long
import dev.letsmoe.wayfare.engine.table
import dev.letsmoe.wayfare.engine.tableOf
import dev.letsmoe.wayfare.engine.text
import kotlin.random.Random

/** One thing a player can do right now, read from their view. */
data class Choice(
    val action: String,
    val args: Value.Table,
    val team: Boolean,
    val needsLocation: Boolean,
)

/**
 * A player who taps random buttons. It reads the same view the app renders and fills in forms the
 * way a person could, so it can play any game without knowing its rules. Most of what it does is
 * nonsense and gets rejected, which is the point: rejections and odd orders must converge too.
 */
class RandomBot(
    private val random: Random,
    private val area: Area,
) {
    /** A rectangle in microdegrees where bots wander. */
    data class Area(
        val minLat: Long,
        val maxLat: Long,
        val minLon: Long,
        val maxLon: Long,
    )

    fun randomLocation(): GeoPoint =
        GeoPoint(random.nextLong(area.minLat, area.maxLat + 1), random.nextLong(area.minLon, area.maxLon + 1), 10)

    /** Everything the view offers. */
    fun choices(view: Value.Table): List<Choice> {
        val widgets =
            view["widgets"]
                .table
                ?.items
                .orEmpty()
                .mapNotNull { it.table }
        return widgets.flatMap { widget ->
            when (widget["type"].text) {
                "actions" -> {
                    widget["actions"]
                        .table
                        ?.items
                        .orEmpty()
                        .mapNotNull { it.table }
                        .map { fromSpec(it, view) }
                }

                "hand" -> {
                    handChoices(widget, view)
                }

                "questions" -> {
                    questionChoices(widget)
                }

                "claims" -> {
                    claimChoices(widget)
                }

                else -> {
                    emptyList()
                }
            }
        }
    }

    private fun fromSpec(
        spec: Value.Table,
        view: Value.Table,
    ): Choice {
        val preset = spec["args"].table?.fields.orEmpty()
        val filled =
            spec["fields"]
                .table
                ?.items
                .orEmpty()
                .mapNotNull { it.table }
                .associate { field -> fieldValue(field, view) }
        return Choice(
            action = spec["action"].text.orEmpty(),
            args = Value.Table(fields = filled + preset),
            team = spec["team"].bool == true,
            needsLocation = spec["needs_location"].bool == true,
        )
    }

    private fun fieldValue(
        field: Value.Table,
        view: Value.Table,
    ): Pair<String, Value> {
        val name = field["name"].text.orEmpty()
        val value: Value =
            when (field["kind"].text) {
                "choice" -> {
                    field["options"]
                        .table
                        ?.items
                        ?.randomOrNull(random)
                        ?.table
                        ?.get("value") ?: Value.Nil
                }

                "number" -> {
                    Value.Integer(random.nextLong(field["min"].long ?: 0, (field["max"].long ?: 10) + 1))
                }

                "text" -> {
                    Value.Text(listOf("we did it", "here", "x").random(random))
                }

                "photo" -> {
                    if (random.nextBoolean()) tableOf("thumb" to "AAAA") else Value.Nil
                }

                "point" -> {
                    randomLocation().let { tableOf("lat" to it.latE6, "lon" to it.lonE6) }
                }

                "cards" -> {
                    randomCards(view, field["count"].long?.toInt())
                }

                "station" -> {
                    Value.Text("alex")
                }

                else -> {
                    Value.Nil
                }
            }
        return name to value
    }

    private fun randomCards(
        view: Value.Table,
        count: Int?,
    ): Value {
        val uids = handUids(view).shuffled(random)
        return dev.letsmoe.wayfare.engine
            .valueOf(uids.take(count ?: random.nextInt(0, uids.size + 1)))
    }

    private fun handUids(view: Value.Table): List<String> =
        view["widgets"]
            .table
            ?.items
            .orEmpty()
            .mapNotNull { it.table }
            .filter { it["type"].text == "hand" }
            .flatMap { hand ->
                hand["cards"]
                    .table
                    ?.items
                    .orEmpty()
                    .mapNotNull { it.table?.get("uid")?.text }
            }

    private fun handChoices(
        hand: Value.Table,
        view: Value.Table,
    ): List<Choice> =
        hand["cards"].table?.items.orEmpty().mapNotNull { it.table }.flatMap { card ->
            card["actions"]
                .table
                ?.items
                .orEmpty()
                .mapNotNull { it.table }
                .map { fromSpec(it, view) }
        }

    private fun questionChoices(widget: Value.Table): List<Choice> =
        widget["items"]
            .table
            ?.items
            .orEmpty()
            .mapNotNull { it.table }
            .filter { it["answerable"].bool == true }
            .map { question ->
                val answer = question["answers"].table?.items?.randomOrNull(random) ?: Value.Text("yes")
                val args = tableOf("question" to question["id"], "answer" to answer, "photo" to tableOf("thumb" to "AAAA"))
                Choice("answer", args, team = false, needsLocation = false)
            }

    private fun claimChoices(widget: Value.Table): List<Choice> =
        widget["items"].table?.items.orEmpty().mapNotNull { it.table }.flatMap { claim ->
            val id = claim["id"]
            buildList {
                if (claim["can_accept"].bool == true) add(Choice("claim_accept", tableOf("claim" to id), false, false))
                if (claim["can_dispute"].bool == true) add(Choice("claim_dispute", tableOf("claim" to id), false, false))
                if (claim["can_vote"].bool == true) {
                    add(Choice("claim_vote", tableOf("claim" to id, "accept" to random.nextBoolean()), false, false))
                }
                if (claim["can_withdraw"].bool == true && random.nextInt(4) == 0) {
                    add(Choice("claim_withdraw", tableOf("claim" to id), false, false))
                }
            }
        }
}
