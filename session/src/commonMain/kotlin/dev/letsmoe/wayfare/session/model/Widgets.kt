package dev.letsmoe.wayfare.session.model

import dev.letsmoe.wayfare.engine.Value

/**
 * What a game script asks the app to draw, parsed from its view (see `stdlib/ui.lua` and
 * docs/game-authoring.md). The app renders each type with one standard component.
 */
public sealed interface Widget {
    public data class Header(
        val title: String,
        val subtitle: String?,
    ) : Widget

    public data class Text(
        val text: String,
        val tone: Tone,
    ) : Widget

    /** A countdown to [at], or a count-up from [since]; both in ms since the epoch. */
    public data class Timer(
        val label: String,
        val at: Long?,
        val since: Long?,
    ) : Widget

    public data class Map(
        val zones: List<Zone>,
        val markers: List<Marker>,
        val players: PlayerVisibility,
    ) : Widget

    public data class Actions(
        val actions: List<ActionSpec>,
    ) : Widget

    public data class Hand(
        val title: String?,
        val cards: List<CardItem>,
        val limit: Int?,
    ) : Widget

    public data class Card(
        val title: String,
        val text: String,
        val kind: String?,
        val value: Long?,
    ) : Widget

    public data class Questions(
        val title: String?,
        val items: List<QuestionItem>,
    ) : Widget

    public data class Claims(
        val items: List<ClaimItem>,
    ) : Widget

    public data class Scoreboard(
        val title: String?,
        val rows: List<ScoreRow>,
        val unit: ScoreUnit,
    ) : Widget

    public data class Bingo(
        val size: Int,
        val cells: List<BingoCell>,
    ) : Widget
}

public enum class Tone { Default, Muted, Accent, Success, Warning, Danger }

public enum class PlayerVisibility { None, Team, All }

public enum class ScoreUnit { Points, Milliseconds }

/** A point in microdegrees, as everywhere in game data. */
public data class LatLon(
    val latE6: Long,
    val lonE6: Long,
) {
    val latitude: Double get() = latE6 / 1e6
    val longitude: Double get() = lonE6 / 1e6
}

public sealed interface Zone {
    public val id: String
    public val label: String?
    public val tone: Tone

    public data class Circle(
        override val id: String,
        override val label: String?,
        override val tone: Tone,
        val center: LatLon,
        val radiusMeters: Long,
    ) : Zone

    /** An area made of rings combined by the even-odd rule; [owner] is a team id. */
    public data class Area(
        override val id: String,
        override val label: String?,
        override val tone: Tone,
        val rings: List<List<LatLon>>,
        val owner: String?,
    ) : Zone
}

public data class Marker(
    val position: LatLon,
    val label: String?,
    val tone: Tone,
)

/** A button the player can press; with [fields] it opens a form first. */
public data class ActionSpec(
    val action: String,
    val label: String,
    val fields: List<Field> = emptyList(),
    val presetArgs: Value.Table = Value.Empty,
    val needsLocation: Boolean = false,
    val team: Boolean = false,
    val confirm: String? = null,
    val primary: Boolean = false,
)

public sealed interface Field {
    public val name: String
    public val label: String

    public data class Choice(
        override val name: String,
        override val label: String,
        val options: List<Option>,
    ) : Field

    public data class Text(
        override val name: String,
        override val label: String,
    ) : Field

    public data class Number(
        override val name: String,
        override val label: String,
        val min: Long?,
        val max: Long?,
    ) : Field

    /** The app takes a photo and attaches it (see [PhotoAttachment]). */
    public data class Photo(
        override val name: String,
        override val label: String,
    ) : Field

    /** The player taps a point on the map. */
    public data class Point(
        override val name: String,
        override val label: String,
    ) : Field

    /** The player picks cards from their hand; [count] exactly, or any number if null. */
    public data class Cards(
        override val name: String,
        override val label: String,
        val count: Int?,
    ) : Field

    /** The player picks one of the game's stations. */
    public data class Station(
        override val name: String,
        override val label: String,
    ) : Field
}

public data class Option(
    val value: Value,
    val label: String,
    val group: String?,
)

public data class CardItem(
    val uid: String,
    val title: String,
    val text: String,
    val kind: String?,
    val actions: List<ActionSpec>,
)

public data class QuestionItem(
    val id: String,
    val category: String,
    val text: String,
    val askedBy: String?,
    val deadline: Long?,
    val answer: String?,
    /** The event that carried the answer, to show an answer photo from the log. */
    val answerEvent: String?,
    val onTime: Boolean?,
    val answerable: Boolean,
    val answers: List<String>,
    val fields: List<Field>,
)

public enum class ClaimStatus { Open, Disputed, Accepted, Rejected, Withdrawn }

public data class ClaimItem(
    val id: String,
    val kind: String,
    val team: String,
    val by: String,
    val text: String,
    val status: ClaimStatus,
    val deadline: Long?,
    /** The event whose body holds the photo, if any. */
    val photoEvent: String?,
    val canAccept: Boolean,
    val canDispute: Boolean,
    val canVote: Boolean,
    val canWithdraw: Boolean,
)

public data class ScoreRow(
    val team: String,
    val score: Long,
    val detail: String?,
)

public data class BingoCell(
    val id: String,
    val text: String,
    val owner: String?,
)
