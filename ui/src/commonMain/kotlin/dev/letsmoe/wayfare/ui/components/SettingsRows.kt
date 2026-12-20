package dev.letsmoe.wayfare.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSliderState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.letsmoe.wayfare.ui.icons.WayfareIcons
import dev.letsmoe.wayfare.ui.theme.WayfareTheme
import dev.letsmoe.wayfare.ui.theme.wayfareSliderColors
import dev.letsmoe.wayfare.ui.theme.wayfareSwitchColors
import kotlin.math.roundToInt

/** A titled group of rows. */
@Composable
fun SettingsSection(
    title: String,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = WayfareTheme.colors.textMuted,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        )
        content()
    }
}

/** A setting that is on or off; the whole row toggles it. */
@Composable
fun SettingsSwitchRow(
    title: String,
    isChecked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    description: String? = null,
) {
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .toggleable(value = isChecked, role = Role.Switch, onValueChange = onCheckedChange)
                .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.bodyLarge)
            if (description != null) {
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = WayfareTheme.colors.textDim,
                )
            }
        }
        Switch(checked = isChecked, onCheckedChange = null, colors = wayfareSwitchColors())
    }
}

/** A row that opens another page; [description] says what is behind it. */
@Composable
fun SettingsNavigationRow(
    title: String,
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.bodyLarge)
            Text(
                text = description,
                style = MaterialTheme.typography.bodyMedium,
                color = WayfareTheme.colors.textDim,
            )
        }
        Icon(
            WayfareIcons.ChevronRight,
            contentDescription = null,
            tint = WayfareTheme.colors.textDim,
            modifier = Modifier.size(18.dp),
        )
    }
}

/** A whole-number setting picked on a slider; [valueLabel] shows the current value, e.g. `6 km`. */
@Composable
fun SettingsSliderRow(
    title: String,
    value: Int,
    valueRange: IntRange,
    valueLabel: String,
    onValueChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(text = title, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            Text(
                text = valueLabel,
                style = MaterialTheme.typography.bodyMedium,
                color = WayfareTheme.colors.textMuted,
                textAlign = TextAlign.End,
                modifier = Modifier.widthIn(min = 40.dp),
            )
        }
        val state =
            rememberSliderState(
                value = value.toFloat(),
                steps = valueRange.last - valueRange.first - 1,
                trackRange = valueRange.first.toFloat()..valueRange.last.toFloat(),
            )
        Slider(
            state = state,
            onValueChange = {
                state.value = it
                onValueChange(it.roundToInt())
            },
            colors = wayfareSliderColors(),
        )
    }
}

/**
 * A setting picked from a short list of values on a slider with one stop per value, for sizes
 * that range too widely for a linear slider. [stepCount] values are numbered from 0; the slider
 * reports the index of the stop, and [valueLabel] shows the current value, e.g. `50 km`.
 */
@Composable
fun SettingsStepSliderRow(
    title: String,
    index: Int,
    stepCount: Int,
    valueLabel: String,
    onIndexChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(text = title, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            Text(
                text = valueLabel,
                style = MaterialTheme.typography.bodyMedium,
                color = WayfareTheme.colors.textMuted,
                textAlign = TextAlign.End,
                modifier = Modifier.widthIn(min = 40.dp),
            )
        }
        val state =
            rememberSliderState(
                value = index.toFloat(),
                steps = maxOf(stepCount - 2, 0),
                trackRange = 0f..maxOf(stepCount - 1, 1).toFloat(),
            )
        Slider(
            state = state,
            onValueChange = {
                state.value = it
                onIndexChange(it.roundToInt())
            },
            colors = wayfareSliderColors(),
        )
    }
}
