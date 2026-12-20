package dev.letsmoe.wayfare.ui.widgets

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import dev.letsmoe.wayfare.engine.Value
import dev.letsmoe.wayfare.session.ActionResult
import dev.letsmoe.wayfare.session.model.ActionSpec
import dev.letsmoe.wayfare.session.model.GameScreen
import dev.letsmoe.wayfare.session.model.LatLon
import dev.letsmoe.wayfare.session.model.PlayerPosition
import dev.letsmoe.wayfare.ui.forms.FieldValue
import kotlinx.coroutines.delay
import kotlin.time.Clock

/** What widgets can ask the game to do. Implemented by the game's view model. */
interface GameActions {
    /** Performs the action; a refusal is also shown to the player as a message. */
    suspend fun perform(
        action: ActionSpec,
        args: Map<String, Value> = emptyMap(),
    ): ActionResult

    /** Takes a photo and attaches it to the game; null if the player cancelled or it failed. */
    suspend fun takePhoto(): FieldValue.Photo?

    /** The logged event with this id, to show a photo it carries. */
    fun eventBody(eventId: String): Value?
}

/** Everything a widget needs to draw itself and to act. */
@Stable
class GameContext(
    val screen: GameScreen,
    val positions: List<PlayerPosition>,
    val myLocation: LatLon?,
    val actions: GameActions,
    /** True while an action is on its way, so buttons do not fire twice. */
    val busy: Boolean = false,
)

/** The clock timers tick against, in ms since the epoch. Replaced in tests and previews. */
val LocalClock = compositionLocalOf<() -> Long> { { Clock.System.now().toEpochMilliseconds() } }

/**
 * The current time, updated every second.
 *
 * TODO(session): the game's `now` can differ from this phone's clock (clock skew, see ARCHITECTURE.md). The
 * session should offer a corrected clock; until then timers use the phone's own.
 */
@Composable
fun rememberNowMillis(): Long {
    val clock = LocalClock.current
    val now by produceState(clock()) {
        while (true) {
            delay(TICK_MILLIS)
            value = clock()
        }
    }
    return now
}

private const val TICK_MILLIS = 1_000L
