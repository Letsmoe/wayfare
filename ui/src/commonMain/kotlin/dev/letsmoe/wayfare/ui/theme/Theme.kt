package dev.letsmoe.wayfare.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.SliderColors
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SwitchColors
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/** Design tokens that Material 3's colour scheme has no slot for. */
@Immutable
class WayfareColors(
    val surfaceRaised: Color = SurfaceRaised,
    val surfaceHover: Color = SurfaceHover,
    val border: Color = Border,
    val borderStrong: Color = BorderStrong,
    val textMuted: Color = TextMuted,
    val textDim: Color = TextDim,
    val accent: Color = Accent,
    val success: Color = Success,
    val warning: Color = Warning,
)

private val LocalWayfareColors = staticCompositionLocalOf { WayfareColors() }

/** Access to the extra tokens: `WayfareTheme.colors.textDim`. */
object WayfareTheme {
    val colors: WayfareColors
        @Composable
        @ReadOnlyComposable
        get() = LocalWayfareColors.current
}

private val WayfareColorScheme =
    darkColorScheme(
        primary = Ink,
        onPrimary = OnInk,
        primaryContainer = SurfaceHover,
        onPrimaryContainer = TextPrimary,
        secondary = SurfaceHover,
        onSecondary = TextPrimary,
        secondaryContainer = SurfaceHover,
        onSecondaryContainer = TextPrimary,
        tertiary = Accent,
        background = Canvas,
        onBackground = TextPrimary,
        surface = Surface,
        onSurface = TextPrimary,
        surfaceVariant = SurfaceRaised,
        onSurfaceVariant = TextMuted,
        surfaceContainerLowest = Canvas,
        surfaceContainerLow = Surface,
        surfaceContainer = Surface,
        surfaceContainerHigh = SurfaceRaised,
        surfaceContainerHighest = SurfaceHover,
        outline = BorderStrong,
        outlineVariant = Border,
        error = Danger,
        onError = OnInk,
    )

private val WayfareShapes =
    Shapes(
        extraSmall = RoundedCornerShape(6.dp),
        small = RoundedCornerShape(10.dp),
        medium = RoundedCornerShape(14.dp),
        large = RoundedCornerShape(20.dp),
        extraLarge = RoundedCornerShape(28.dp),
    )

/** A switch that is lit in the accent when on and a quiet raised track when off. */
@Composable
fun wayfareSwitchColors(): SwitchColors =
    SwitchDefaults.colors(
        checkedThumbColor = OnInk,
        checkedTrackColor = Accent,
        checkedBorderColor = Color.Transparent,
        uncheckedThumbColor = TextMuted,
        uncheckedTrackColor = SurfaceHover,
        uncheckedBorderColor = BorderStrong,
    )

/** A slider drawn in the accent over a quiet raised track. */
@Composable
fun wayfareSliderColors(): SliderColors =
    SliderDefaults.colors(
        thumbColor = Accent,
        activeTrackColor = Accent,
        inactiveTrackColor = SurfaceHover,
    )

/** The app's theme. There is only a dark one: the game is played outdoors at night as often as not. */
@Composable
fun WayfareTheme(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalWayfareColors provides WayfareColors()) {
        MaterialTheme(
            colorScheme = WayfareColorScheme,
            typography = WayfareTypography,
            shapes = WayfareShapes,
        ) {
            // Without a content colour, text defaults to black on the dark canvas.
            CompositionLocalProvider(LocalContentColor provides WayfareColorScheme.onSurface, content = content)
        }
    }
}
