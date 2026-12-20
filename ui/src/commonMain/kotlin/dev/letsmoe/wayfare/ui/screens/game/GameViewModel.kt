package dev.letsmoe.wayfare.ui.screens.game

import androidx.lifecycle.ViewModel
import dev.letsmoe.wayfare.engine.Value
import dev.letsmoe.wayfare.session.ActionResult
import dev.letsmoe.wayfare.session.GameSession
import dev.letsmoe.wayfare.session.model.ActionSpec
import dev.letsmoe.wayfare.ui.forms.FieldValue
import dev.letsmoe.wayfare.ui.platform.Platform
import dev.letsmoe.wayfare.ui.widgets.GameActions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

/**
 * One open game: what its screens show, and what they may do. Everything the player tries goes
 * through here so that a refusal always reaches them as a message.
 */
class GameViewModel(
    val session: GameSession,
    private val platform: Platform,
) : ViewModel(),
    GameActions {
    private val mutableMessages = MutableSharedFlow<String>(extraBufferCapacity = MESSAGE_BUFFER)

    /** Short messages to show in a snackbar. */
    val messages: SharedFlow<String> = mutableMessages

    private val inFlight = MutableStateFlow(0)

    /** Whether an action is on its way. */
    val busy: StateFlow<Int> = inFlight

    /** Runs [block] and reports its result as a message if it did not work out. */
    suspend fun report(block: suspend () -> ActionResult): ActionResult {
        inFlight.update { it + 1 }
        try {
            val result = block()
            messageOf(result)?.let { mutableMessages.tryEmit(it) }
            return result
        } finally {
            inFlight.update { it - 1 }
        }
    }

    override suspend fun perform(
        action: ActionSpec,
        args: Map<String, Value>,
    ): ActionResult = report { session.perform(action, args) }

    override suspend fun takePhoto(): FieldValue.Photo? =
        try {
            platform.takePhoto()?.let { jpeg -> FieldValue.Photo(session.attachPhoto(jpeg), jpeg) }
        } catch (e: CancellationException) {
            throw e
        } catch (
            @Suppress("TooGenericExceptionCaught") e: Exception,
        ) {
            mutableMessages.tryEmit("Could not attach the photo: ${e.message ?: "unknown error"}")
            null
        }

    override fun eventBody(eventId: String): Value? = session.eventBody(eventId)

    companion object {
        private const val MESSAGE_BUFFER = 8

        /** The message to show for a result, or null if it worked. */
        fun messageOf(result: ActionResult): String? =
            when (result) {
                ActionResult.Done -> null
                is ActionResult.Refused -> result.reason
                is ActionResult.Unavailable -> result.reason
            }
    }
}
