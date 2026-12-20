package dev.letsmoe.wayfare.ui.preview

import dev.letsmoe.wayfare.engine.Value
import dev.letsmoe.wayfare.engine.tableOf
import dev.letsmoe.wayfare.session.model.ActionSpec
import dev.letsmoe.wayfare.session.model.BingoCell
import dev.letsmoe.wayfare.session.model.CardItem
import dev.letsmoe.wayfare.session.model.ClaimItem
import dev.letsmoe.wayfare.session.model.ClaimStatus
import dev.letsmoe.wayfare.session.model.ConnectionState
import dev.letsmoe.wayfare.session.model.FeedEntry
import dev.letsmoe.wayfare.session.model.Field
import dev.letsmoe.wayfare.session.model.GameResult
import dev.letsmoe.wayfare.session.model.GameScreen
import dev.letsmoe.wayfare.session.model.LatLon
import dev.letsmoe.wayfare.session.model.Marker
import dev.letsmoe.wayfare.session.model.Option
import dev.letsmoe.wayfare.session.model.Phase
import dev.letsmoe.wayfare.session.model.PlayerInfo
import dev.letsmoe.wayfare.session.model.PlayerVisibility
import dev.letsmoe.wayfare.session.model.QuestionItem
import dev.letsmoe.wayfare.session.model.ScoreRow
import dev.letsmoe.wayfare.session.model.ScoreUnit
import dev.letsmoe.wayfare.session.model.SharePolicy
import dev.letsmoe.wayfare.session.model.TeamInfo
import dev.letsmoe.wayfare.session.model.Tone
import dev.letsmoe.wayfare.session.model.Widget
import dev.letsmoe.wayfare.session.model.Zone

private const val MINUTE = 60_000L

/** The "now" of every canned screen; timers are drawn relative to it. */
const val PREVIEW_NOW = 1_800_000_000_000L

private val Players =
    listOf(
        PlayerInfo("p-ana", "Ana", "team-1"),
        PlayerInfo("p-ben", "Ben", "team-1"),
        PlayerInfo("p-caro", "Caro", "team-2"),
        PlayerInfo("p-dan", "Dan", null),
    )

private val Teams =
    listOf(
        TeamInfo("team-1", "Blue", "#56B4E9"),
        TeamInfo("team-2", "Orange", null),
    )

private fun point(
    dLat: Long,
    dLon: Long,
) = LatLon(PreviewCenter.latE6 + dLat, PreviewCenter.lonE6 + dLon)

private fun base(
    id: String,
    name: String,
    phase: Phase,
    widgets: List<Widget>,
    feed: List<FeedEntry> = emptyList(),
    result: GameResult? = null,
    corrections: List<String> = emptyList(),
): GameScreen =
    GameScreen(
        gameId = id,
        gameName = name,
        phase = phase,
        now = PREVIEW_NOW,
        me = "p-ana",
        myTeam = "team-1",
        creator = "p-ana",
        players = Players,
        teams = Teams,
        widgets = widgets,
        feed = feed,
        result = result,
        share = SharePolicy(SharePolicy.Mode.Always, null, SharePolicy.Audience.Team),
        connection = ConnectionState(relaysConnected = 4, relaysTotal = 6, unsentEvents = 0, lastReceivedAt = PREVIEW_NOW - 20_000),
        corrections = corrections,
    )

/** Canned screens that together use every widget type, for previews and tests without the engine. */
object PreviewScreens {
    fun lobby(): GameScreen = base("preview-lobby", "Saturday in Berlin", Phase.Lobby, emptyList())

    /** Hide and seek, hiders' view: hiding timer, hand, a map with the zone, questions. */
    fun hiding(): GameScreen =
        base(
            "preview-hiding",
            "Hide and seek",
            Phase.Running,
            listOf(
                Widget.Header("Round 1: hiding", "Get away and pick a station"),
                Widget.Timer("Time to hide", at = PREVIEW_NOW + 24 * MINUTE + 31_000, since = null),
                Widget.Map(
                    listOf(circleZone()),
                    listOf(Marker(point(3_000, -4_000), "Alexanderplatz", Tone.Accent)),
                    PlayerVisibility.Team,
                ),
                Widget.Actions(
                    listOf(
                        pickStation(),
                        ActionSpec("end_hiding", "I am hidden", primary = true, confirm = "Tell the seekers you are hidden?"),
                    ),
                ),
                Widget.Hand("Your cards", hand(), limit = 6),
                Widget.Questions("Questions", listOf(answerableQuestion(), photoQuestion())),
                Widget.Text("Seekers cannot see you until the timer ends.", Tone.Muted),
            ),
            feed = listOf(FeedEntry("f1", PREVIEW_NOW - 3 * MINUTE, "Round started", "Blue are hiding.", "info")),
        )

    /** Hide and seek, seekers' view: running timer, claims, answered questions, scoreboard. */
    fun seeking(): GameScreen =
        base(
            "preview-seeking",
            "Hide and seek",
            Phase.Running,
            listOf(
                Widget.Header("Round 1: seeking", "Orange are hiding"),
                Widget.Timer("Seeking for", at = null, since = PREVIEW_NOW - 17 * MINUTE),
                Widget.Map(
                    listOf(circleZone(), areaZone()),
                    listOf(Marker(point(-2_000, 3_000), "Landmark", Tone.Warning)),
                    PlayerVisibility.All,
                ),
                Widget.Actions(
                    listOf(askQuestion(), ActionSpec("found", "We found them", fields = listOf(Field.Photo("photo", "Photo (optional)")))),
                ),
                Widget.Card("Find the red door", "Photograph a red door within 10 minutes.", "photo", 3),
                Widget.Questions("Questions", listOf(answeredQuestion(), lateQuestion(), vetoedQuestion())),
                Widget.Claims(listOf(openClaim(), disputedClaim())),
                Widget.Scoreboard(
                    "Rounds",
                    listOf(ScoreRow("team-1", 1_935_000, "Round 1"), ScoreRow("team-2", 2_410_000, null)),
                    ScoreUnit.Milliseconds,
                ),
            ),
            feed =
                listOf(
                    FeedEntry("f2", PREVIEW_NOW - 5 * MINUTE, "Answer", "Is it north of the river? yes", "answer"),
                    FeedEntry("f3", PREVIEW_NOW - 26 * 60 * MINUTE, null, "The game started.", "info"),
                ),
            corrections = listOf("A late answer from Caro changed the score of Blue."),
        )

    /** Bingo with owned cells, the current challenge and scores. */
    fun bingo(): GameScreen =
        base(
            "preview-bingo",
            "Bingo night",
            Phase.Running,
            listOf(
                Widget.Header("Bingo", "Complete a row"),
                Widget.Timer("Time left", at = PREVIEW_NOW + 95 * MINUTE, since = null),
                Widget.Bingo(3, bingoCells()),
                Widget.Actions(
                    listOf(
                        ActionSpec(
                            "complete",
                            "Complete a square",
                            primary = true,
                            fields = listOf(bingoChoice(), Field.Photo("photo", "Photo")),
                        ),
                    ),
                ),
                Widget.Scoreboard(
                    "Squares",
                    listOf(ScoreRow("team-1", 3, null), ScoreRow("team-2", 2, "one square from a row")),
                    ScoreUnit.Points,
                ),
            ),
        )

    fun finished(): GameScreen =
        base(
            "preview-finished",
            "Claim the map",
            Phase.Finished,
            listOf(
                Widget.Header("Game over", null),
                Widget.Map(
                    listOf(areaZone("a", "team-1"), areaZone("b", "team-2", 6_000), areaZone("c", null, 12_000)),
                    emptyList(),
                    PlayerVisibility.None,
                ),
                Widget.Scoreboard("Regions", listOf(ScoreRow("team-1", 7, "7 regions"), ScoreRow("team-2", 4, null)), ScoreUnit.Points),
            ),
            result = GameResult("team-1"),
        )

    val all: List<GameScreen> get() = listOf(lobby(), hiding(), seeking(), bingo(), finished())

    private fun circleZone() = Zone.Circle("zone", "Hiding zone", Tone.Accent, point(0, 0), 500)

    private fun areaZone(
        id: String = "area",
        owner: String? = "team-1",
        dLon: Long = 0,
    ): Zone.Area {
        val ring = listOf(point(4_000, dLon + 2_000), point(4_000, dLon + 6_000), point(8_000, dLon + 6_000), point(8_000, dLon + 2_000))
        return Zone.Area(id, "Region $id", Tone.Default, listOf(ring), owner)
    }

    private fun pickStation() =
        ActionSpec(
            "settle",
            "Pick your station",
            fields = listOf(Field.Choice("station", "Station", (1..4).map { Option(Value.Text("s$it"), "Station $it", null) })),
            team = true,
        )

    private fun askQuestion() =
        ActionSpec(
            "ask",
            "Ask a question",
            primary = true,
            fields =
                listOf(
                    Field.Choice(
                        "question",
                        "Question",
                        (1..16).map { Option(Value.Text("q$it"), "Question number $it", if (it <= 8) "Radar" else "Matching") },
                    ),
                    Field.Point("landmark", "Landmark (Closer questions only)"),
                ),
            needsLocation = true,
        )

    private fun hand() =
        listOf(
            CardItem(
                "c1",
                "Curse of the Slow Walk",
                "Seekers may only walk for 10 minutes.",
                "curse",
                listOf(ActionSpec("use", "Use", team = true), ActionSpec("discard", "Discard", team = true)),
            ),
            CardItem("c2", "Time bonus", "Adds 5 minutes to your hiding time.", "time", listOf(ActionSpec("use", "Use", team = true))),
            CardItem(
                "c3",
                "Swap",
                "Swap cards with the draw pile.",
                "power",
                listOf(ActionSpec("use", "Use", fields = listOf(Field.Cards("cards", "Cards to swap", 2)), team = true)),
            ),
            CardItem("c4", "Mystery", "Something unexpected.", null, emptyList()),
        )

    private fun answerableQuestion() =
        QuestionItem(
            "q1",
            "Radar",
            "Are you within 2 km of the TV tower?",
            "team-2",
            PREVIEW_NOW + 4 * MINUTE,
            null,
            null,
            null,
            true,
            listOf("yes", "no"),
            emptyList(),
        )

    private fun photoQuestion() =
        QuestionItem(
            "q2",
            "Photo",
            "Send a photo of the tallest building you can see.",
            "team-2",
            PREVIEW_NOW + 8 * MINUTE,
            null,
            null,
            null,
            true,
            emptyList(),
            listOf(Field.Photo("photo", "Photo")),
        )

    private fun answeredQuestion() =
        QuestionItem(
            "q3",
            "Matching",
            "Is your station in the same district as ours?",
            "team-1",
            null,
            "no",
            null,
            true,
            false,
            emptyList(),
            emptyList(),
        )

    private fun lateQuestion() =
        QuestionItem("q4", "Radar", "Are you north of the river?", "team-1", null, "yes", "e-photo", false, false, emptyList(), emptyList())

    private fun vetoedQuestion() =
        QuestionItem("q5", "Photo", "Photograph a bridge.", "team-1", null, "vetoed", null, null, false, emptyList(), emptyList())

    private fun openClaim() =
        ClaimItem(
            "k1",
            "square",
            "team-2",
            "p-caro",
            "Photographed a red door",
            ClaimStatus.Open,
            PREVIEW_NOW + 3 * MINUTE,
            "e-photo",
            canAccept = true,
            canDispute = true,
            canVote = false,
            canWithdraw = false,
        )

    private fun disputedClaim() =
        ClaimItem(
            "k2",
            "region",
            "team-1",
            "p-ana",
            "Claimed Mitte",
            ClaimStatus.Disputed,
            PREVIEW_NOW + 2 * MINUTE,
            null,
            canAccept = false,
            canDispute = false,
            canVote = false,
            canWithdraw = true,
        )

    private fun bingoChoice() =
        Field.Choice(
            "square",
            "Square",
            bingoCells()
                .filter {
                    it.owner == null
                }.map { Option(Value.Text(it.id), it.text, null) },
        )

    private fun bingoCells() =
        listOf(
            BingoCell("b1", "A dog in a coat", "team-1"),
            BingoCell("b2", "Street musician", null),
            BingoCell("b3", "Red door", "team-2"),
            BingoCell("b4", "Someone with a balloon", null),
            BingoCell("b5", "Free space", "team-1"),
            BingoCell("b6", "A statue", null),
            BingoCell("b7", "Double-decker bus", "team-2"),
            BingoCell("b8", "Ice cream", null),
            BingoCell("b9", "A bridge with locks on it", "team-1"),
        )
}

/** A tiny JPEG, so photo thumbnails have something to decode in previews and tests. */
object PreviewPhoto {
    const val BASE64 =
        "/9j/4AAQSkZJRgABAQEASABIAAD/2wBDAP//////////////////////////////////////////////////////////////////////////////////////" +
            "wgALCAABAAEBAREA/8QAFBABAAAAAAAAAAAAAAAAAAAAAP/aAAgBAQABPxA="

    val bytes: ByteArray =
        kotlin.io.encoding.Base64
            .decode(BASE64)

    /** The body of an event that carries this photo, as `GameSession.eventBody` returns it. */
    val eventBody: Value = tableOf("args" to tableOf("photo" to tableOf("thumb" to BASE64)))
}
