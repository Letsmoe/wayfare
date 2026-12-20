package dev.letsmoe.wayfare.ui.theme

import androidx.compose.ui.graphics.Color
import dev.letsmoe.wayfare.session.model.GameScreen
import dev.letsmoe.wayfare.session.model.TeamInfo
import dev.letsmoe.wayfare.session.model.Tone

/**
 * Colours that tell teams apart. The first six follow the Okabe-Ito palette, which stays distinct
 * under the common kinds of colour blindness, lightened a little to read on the dark canvas.
 * Teams are also always shown with their name, so colour is never the only cue.
 */
object TeamPalette {
    val hex: List<String> =
        listOf("#56B4E9", "#E69F00", "#3DBE9A", "#CC79A7", "#F0E442", "#8C8CF0")

    private val colors: List<Color> = hex.map { checkNotNull(parseHex(it)) }

    /** The palette colour for the team at [index], wrapping around. */
    fun colorAt(index: Int): Color = colors[index.mod(colors.size)]

    /** The team's own colour if it has a valid one, else the palette colour for its [index]. */
    fun resolve(
        hex: String?,
        index: Int,
    ): Color = hex?.let(::parseHex) ?: colorAt(index)

    /** Parses `#RRGGBB` or `RRGGBB`; null for anything else. */
    fun parseHex(text: String): Color? {
        val digits = text.trim().removePrefix("#")
        if (digits.length != HEX_LENGTH) return null
        val rgb = digits.toLongOrNull(HEX_RADIX) ?: return null
        return Color(OPAQUE or rgb)
    }

    private const val HEX_LENGTH = 6
    private const val HEX_RADIX = 16
    private const val OPAQUE = 0xFF000000L
}

/** The colour a view tone is drawn in. */
fun Tone.color(): Color =
    when (this) {
        Tone.Default -> TextPrimary
        Tone.Muted -> TextMuted
        Tone.Accent -> Accent
        Tone.Success -> Success
        Tone.Warning -> Warning
        Tone.Danger -> Danger
    }

/** The colour of the team with [teamId]; a muted grey for no team or an unknown one. */
fun GameScreen.teamColor(teamId: String?): Color {
    val index = teams.indexOfFirst { it.id == teamId }
    return if (index < 0) TextMuted else teams[index].colorAt(index)
}

/** The colour of a team in the list at [index]. */
fun TeamInfo.colorAt(index: Int): Color = TeamPalette.resolve(color, index)
