package dev.letsmoe.wayfare.ui.widgets

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import dev.letsmoe.wayfare.engine.Value
import dev.letsmoe.wayfare.engine.tableOf
import dev.letsmoe.wayfare.session.model.ActionSpec
import dev.letsmoe.wayfare.session.model.Field
import dev.letsmoe.wayfare.session.model.Widget
import dev.letsmoe.wayfare.ui.components.ConfirmDialog
import dev.letsmoe.wayfare.ui.forms.ActionFormSheet
import dev.letsmoe.wayfare.ui.forms.FieldEnvironment
import dev.letsmoe.wayfare.ui.map.MapScene
import dev.letsmoe.wayfare.ui.map.mapSceneOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Starts actions the way their spec asks: an action with fields opens its form, one with a
 * `confirm` question asks first, any other runs at once. Place [Host] once in the widget that owns
 * the runner so the dialog and the sheet have somewhere to appear.
 */
@Stable
class ActionRunner internal constructor(
    private val latest: State<GameContext>,
    private val scope: CoroutineScope,
) {
    // The screen changes all the time; the runner outlives those changes so an open form stays open.
    private val context: GameContext get() = latest.value

    private var confirming by mutableStateOf<ActionSpec?>(null)
    private var form by mutableStateOf<ActionSpec?>(null)

    val busy: Boolean get() = context.busy

    fun start(action: ActionSpec) {
        when {
            action.fields.isNotEmpty() -> form = action
            action.confirm != null -> confirming = action
            else -> run(action)
        }
    }

    private fun run(action: ActionSpec) {
        scope.launch { context.actions.perform(action) }
    }

    @Composable
    fun Host() {
        confirming?.let { action ->
            ConfirmDialog(
                title = action.label,
                message = action.confirm.orEmpty(),
                confirmLabel = action.label,
                onConfirm = {
                    confirming = null
                    run(action)
                },
                onDismiss = { confirming = null },
            )
        }
        form?.let { action ->
            ActionFormSheet(
                action = action,
                hand =
                    context.screen.widgets
                        .filterIsInstance<Widget.Hand>()
                        .firstOrNull()
                        ?.cards
                        .orEmpty(),
                stations = null,
                environment = FieldEnvironment(context.actions, context.myLocation, baseMapOf(context)),
                onDismiss = { form = null },
            )
        }
    }
}

/** The first map of the screen, as a backdrop for choosing points. */
private fun baseMapOf(context: GameContext): MapScene {
    val map =
        context.screen.widgets
            .filterIsInstance<Widget.Map>()
            .firstOrNull() ?: return MapScene()
    return mapSceneOf(map, context.screen, context.positions, context.myLocation)
}

@Composable
fun rememberActionRunner(context: GameContext): ActionRunner {
    val scope = rememberCoroutineScope()
    val latest = rememberUpdatedState(context)
    return remember(scope) { ActionRunner(latest, scope) }
}

/** An action made of a name and preset arguments, such as the answer buttons of a question. */
internal fun presetAction(
    action: String,
    label: String,
    vararg args: Pair<String, Any?>,
    primary: Boolean = false,
    confirm: String? = null,
    fields: List<Field> = emptyList(),
): ActionSpec =
    ActionSpec(
        action = action,
        label = label,
        fields = fields,
        presetArgs = tableOf(*args),
        confirm = confirm,
        primary = primary,
    )

/** `Value` for a boolean argument. */
internal fun flag(value: Boolean): Value = Value.Bool(value)
