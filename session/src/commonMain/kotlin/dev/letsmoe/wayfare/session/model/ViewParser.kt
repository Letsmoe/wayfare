package dev.letsmoe.wayfare.session.model

import dev.letsmoe.wayfare.engine.Value
import dev.letsmoe.wayfare.engine.bool
import dev.letsmoe.wayfare.engine.long
import dev.letsmoe.wayfare.engine.table
import dev.letsmoe.wayfare.engine.text

/**
 * Turns the prelude's view (a [Value]) into the typed [GameScreen]. Lenient by design: a game
 * script that leaves out a field or uses an unknown widget type must not crash the app, so
 * missing data falls back to defaults and unknown widgets are skipped.
 */
public object ViewParser {
    public fun parse(
        gameId: String,
        view: Value.Table,
    ): GameScreen {
        val players =
            view["players"]
                .table
                ?.fields
                .orEmpty()
                .map { (id, record) ->
                    val fields = record.table
                    PlayerInfo(id, fields?.get("name")?.text ?: id.take(8), fields?.get("team")?.text)
                }.sortedBy { it.name.lowercase() }
        val teamsById = view["teams"].table?.fields.orEmpty()
        val order =
            view["team_order"]
                .table
                ?.items
                .orEmpty()
                .mapNotNull { it.text }
        val teams =
            order.mapNotNull { id ->
                teamsById[id]?.table?.let { TeamInfo(id, it["name"].text ?: id, it["color"].text) }
            }
        return GameScreen(
            gameId = gameId,
            gameName = view["game"].table?.get("name")?.text ?: "Game",
            phase = phase(view["phase"].text),
            now = view["now"].long ?: 0,
            me = view["me"].text.orEmpty(),
            myTeam = view["team"].text,
            creator = view["creator"].text,
            players = players,
            teams = teams,
            widgets =
                view["widgets"]
                    .table
                    ?.items
                    .orEmpty()
                    .mapNotNull { it.table?.let(::widget) },
            feed =
                view["feed"]
                    .table
                    ?.items
                    .orEmpty()
                    .mapNotNull { it.table?.let(::feedEntry) },
            result = resultOf(view),
            share = share(view["share"].table),
        )
    }

    private fun resultOf(view: Value.Table): GameResult? =
        if (view["phase"].text == "finished") GameResult(view["result"].table?.get("winner")?.text) else null

    private fun phase(text: String?): Phase =
        when (text) {
            "lobby" -> Phase.Lobby
            "running" -> Phase.Running
            "finished" -> Phase.Finished
            else -> Phase.New
        }

    private fun share(table: Value.Table?): SharePolicy {
        if (table == null) return SharePolicy.Hidden
        val mode =
            when (table["mode"].text) {
                "always" -> SharePolicy.Mode.Always
                "interval" -> SharePolicy.Mode.Interval
                else -> SharePolicy.Mode.Hidden
            }
        val to = if (table["to"].text == "all") SharePolicy.Audience.All else SharePolicy.Audience.Team
        return SharePolicy(mode, table["every"].long, to)
    }

    private fun feedEntry(table: Value.Table): FeedEntry? {
        val id = table["id"].text ?: return null
        return FeedEntry(
            id = id,
            time = table["time"].long ?: 0,
            title = table["title"].text,
            text = table["text"].text.orEmpty(),
            kind = table["kind"].text ?: "info",
        )
    }

    internal fun widget(table: Value.Table): Widget? =
        when (table["type"].text) {
            "header" -> Widget.Header(table["title"].text.orEmpty(), table["subtitle"].text?.takeIf { it.isNotEmpty() })
            "text" -> Widget.Text(table["text"].text.orEmpty(), tone(table["tone"].text))
            "timer" -> Widget.Timer(table["label"].text.orEmpty(), table["at"].long, table["since"].long)
            "map" -> map(table)
            "actions" -> Widget.Actions(list(table["actions"]).map(::action))
            "hand" -> Widget.Hand(table["title"].text, list(table["cards"]).mapNotNull(::card), table["limit"].long?.toInt())
            "card" -> Widget.Card(table["title"].text.orEmpty(), table["text"].text.orEmpty(), table["kind"].text, table["value"].long)
            "questions" -> Widget.Questions(table["title"].text, list(table["items"]).mapNotNull(::question))
            "claims" -> Widget.Claims(list(table["items"]).mapNotNull(::claim))
            "scoreboard" -> scoreboard(table)
            "bingo" -> Widget.Bingo(table["size"].long?.toInt() ?: 0, list(table["cells"]).mapNotNull(::bingoCell))
            else -> null
        }

    private fun list(value: Value): List<Value.Table> =
        value.table
            ?.items
            .orEmpty()
            .mapNotNull { it.table }

    private fun tone(text: String?): Tone =
        when (text) {
            "muted" -> Tone.Muted
            "accent" -> Tone.Accent
            "success" -> Tone.Success
            "warning" -> Tone.Warning
            "danger" -> Tone.Danger
            else -> Tone.Default
        }

    private fun latLon(table: Value.Table?): LatLon? {
        val lat = table?.get("lat")?.long ?: return null
        val lon = table["lon"].long ?: return null
        return LatLon(lat, lon)
    }

    private fun map(table: Value.Table): Widget.Map {
        val zones =
            list(table["zones"]).mapNotNull { zone ->
                val id = zone["id"].text ?: "zone"
                when (zone["kind"].text) {
                    "circle" -> {
                        latLon(zone["center"].table)?.let {
                            Zone.Circle(id, zone["label"].text, tone(zone["tone"].text), it, zone["radius_m"].long ?: 0)
                        }
                    }

                    "area" -> {
                        val rings = list(zone["rings"]).map { ring -> ring.items.mapNotNull { latLon(it.table) } }
                        Zone.Area(id, zone["label"].text, tone(zone["tone"].text), rings, zone["owner"].text)
                    }

                    else -> {
                        null
                    }
                }
            }
        val markers =
            list(table["markers"]).mapNotNull { marker ->
                latLon(marker)?.let { Marker(it, marker["label"].text, tone(marker["tone"].text)) }
            }
        val players =
            when (table["players"].text) {
                "none" -> PlayerVisibility.None
                "all" -> PlayerVisibility.All
                else -> PlayerVisibility.Team
            }
        return Widget.Map(zones, markers, players)
    }

    internal fun action(table: Value.Table): ActionSpec =
        ActionSpec(
            action = table["action"].text.orEmpty(),
            label = table["label"].text ?: table["action"].text.orEmpty(),
            fields = list(table["fields"]).mapNotNull(::field),
            presetArgs = table["args"].table ?: Value.Empty,
            needsLocation = table["needs_location"].bool == true,
            team = table["team"].bool == true,
            confirm = table["confirm"].text,
            primary = table["style"].text == "primary",
        )

    private fun field(table: Value.Table): Field? {
        val name = table["name"].text ?: return null
        val label = table["label"].text ?: name
        return when (table["kind"].text) {
            "choice" -> {
                Field.Choice(
                    name,
                    label,
                    list(table["options"]).map { Option(it["value"], it["label"].text ?: it["value"].toString(), it["group"].text) },
                )
            }

            "text" -> {
                Field.Text(name, label)
            }

            "number" -> {
                Field.Number(name, label, table["min"].long, table["max"].long)
            }

            "photo" -> {
                Field.Photo(name, label)
            }

            "point" -> {
                Field.Point(name, label)
            }

            "cards" -> {
                Field.Cards(name, label, table["count"].long?.toInt())
            }

            "station" -> {
                Field.Station(name, label)
            }

            else -> {
                null
            }
        }
    }

    private fun card(table: Value.Table): CardItem? =
        CardItem(
            uid = table["uid"].text ?: return null,
            title = table["title"].text.orEmpty(),
            text = table["text"].text.orEmpty(),
            kind = table["kind"].text,
            actions = list(table["actions"]).map(::action),
        )

    private fun question(table: Value.Table): QuestionItem? =
        QuestionItem(
            id = table["id"].text ?: return null,
            category = table["category"].text.orEmpty(),
            text = table["text"].text.orEmpty(),
            askedBy = table["asked_by"].text,
            deadline = table["deadline"].long,
            answer = table["answer"].text,
            answerEvent = table["answer_event"].text,
            onTime = table["on_time"].bool,
            answerable = table["answerable"].bool == true,
            answers =
                table["answers"]
                    .table
                    ?.items
                    .orEmpty()
                    .mapNotNull { it.text },
            fields = list(table["fields"]).mapNotNull(::field),
        )

    private fun claim(table: Value.Table): ClaimItem? =
        ClaimItem(
            id = table["id"].text ?: return null,
            kind = table["kind"].text.orEmpty(),
            team = table["team"].text.orEmpty(),
            by = table["by"].text.orEmpty(),
            text = table["text"].text.orEmpty(),
            status =
                when (table["status"].text) {
                    "disputed" -> ClaimStatus.Disputed
                    "accepted" -> ClaimStatus.Accepted
                    "rejected" -> ClaimStatus.Rejected
                    "withdrawn" -> ClaimStatus.Withdrawn
                    else -> ClaimStatus.Open
                },
            deadline = table["deadline"].long,
            photoEvent = table["photo_event"].text,
            canAccept = table["can_accept"].bool == true,
            canDispute = table["can_dispute"].bool == true,
            canVote = table["can_vote"].bool == true,
            canWithdraw = table["can_withdraw"].bool == true,
        )

    private fun scoreboard(table: Value.Table): Widget.Scoreboard =
        Widget.Scoreboard(
            title = table["title"].text,
            rows = list(table["rows"]).map { ScoreRow(it["team"].text.orEmpty(), it["score"].long ?: 0, it["detail"].text) },
            unit = if (table["unit"].text == "ms") ScoreUnit.Milliseconds else ScoreUnit.Points,
        )

    private fun bingoCell(table: Value.Table): BingoCell? =
        BingoCell(table["id"].text ?: return null, table["text"].text.orEmpty(), table["owner"].text)
}
