package dev.letsmoe.wayfare.ui.forms

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.letsmoe.wayfare.session.ActionResult
import dev.letsmoe.wayfare.session.model.ActionSpec
import dev.letsmoe.wayfare.session.model.CardItem
import dev.letsmoe.wayfare.session.model.Option
import dev.letsmoe.wayfare.ui.components.FloatingSheet
import dev.letsmoe.wayfare.ui.components.PrimaryButton
import dev.letsmoe.wayfare.ui.theme.WayfareTheme
import kotlinx.coroutines.launch

/**
 * The bottom sheet for an action with fields: one input per field and a button that sends them.
 * A refusal stays in the sheet as text so the player can change something and try again.
 */
@Composable
fun ActionFormSheet(
    action: ActionSpec,
    hand: List<CardItem>,
    stations: List<Option>?,
    environment: FieldEnvironment,
    onDismiss: () -> Unit,
) {
    val form = remember(action) { FormState(action.fields, hand, stations) }
    val scope = rememberCoroutineScope()
    var sending by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    FloatingSheet(onDismiss = onDismiss) { dismiss ->
        Column(
            modifier =
                Modifier
                    .heightIn(max = SHEET_MAX_HEIGHT)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(action.label, style = MaterialTheme.typography.titleLarge)
            action.confirm?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = WayfareTheme.colors.textMuted) }
            action.fields.forEach { field -> FieldInput(field, form, environment) }
            problem?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
            PrimaryButton(
                text = action.label,
                enabled = form.isComplete,
                loading = sending,
                modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
                onClick = {
                    scope.launch {
                        sending = true
                        problem = null
                        when (val result = environment.actions.perform(action, form.args())) {
                            ActionResult.Done -> dismiss()
                            is ActionResult.Refused -> problem = result.reason
                            is ActionResult.Unavailable -> problem = result.reason
                        }
                        sending = false
                    }
                },
            )
        }
    }
}

private val SHEET_MAX_HEIGHT = 640.dp
