package dev.letsmoe.wayfare.ui.widgets

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.letsmoe.wayfare.session.model.Widget
import dev.letsmoe.wayfare.ui.components.PrimaryButton
import dev.letsmoe.wayfare.ui.components.SecondaryButton

/** The buttons of the game's actions. A primary one is near-white, the others sit on a raised surface. */
@Composable
fun ActionsWidget(
    widget: Widget.Actions,
    context: GameContext,
) {
    val runner = rememberActionRunner(context)
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        widget.actions.forEach { action ->
            val onClick = { runner.start(action) }
            if (action.primary) {
                PrimaryButton(action.label, onClick, Modifier.fillMaxWidth(), enabled = !runner.busy)
            } else {
                SecondaryButton(action.label, onClick, Modifier.fillMaxWidth(), enabled = !runner.busy)
            }
        }
    }
    runner.Host()
}
