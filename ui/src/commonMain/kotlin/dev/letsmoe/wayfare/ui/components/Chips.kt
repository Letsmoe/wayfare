package dev.letsmoe.wayfare.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import dev.letsmoe.wayfare.ui.theme.Ink
import dev.letsmoe.wayfare.ui.theme.OnInk
import dev.letsmoe.wayfare.ui.theme.SurfaceHover
import dev.letsmoe.wayfare.ui.theme.TextPrimary

/** A small rounded label in a colour: a status, a card kind, a category. */
@Composable
fun Chip(
    text: String,
    color: Color,
    modifier: Modifier = Modifier,
) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        color = color,
        modifier =
            modifier
                .clip(RoundedCornerShape(8.dp))
                .background(color.copy(alpha = 0.16f))
                .padding(horizontal = 8.dp, vertical = 3.dp),
    )
}

/**
 * A chip the player can switch on and off, such as a kind of station. Selected chips are
 * near-white like a primary button, so what is on is visible at a glance.
 *
 * @param exclusive true when choosing this chip deselects the others (a radio button for screen
 *   readers); false when each chip is on or off by itself (a checkbox).
 */
@Composable
fun ChoiceChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    exclusive: Boolean = false,
) {
    val shape = RoundedCornerShape(12.dp)
    val base =
        modifier
            .heightIn(min = 40.dp)
            .clip(shape)
            .background(if (selected) Ink else SurfaceHover)
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color = if (selected) OnInk else TextPrimary,
        modifier =
            (
                if (exclusive) {
                    base.selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
                } else {
                    base.toggleable(value = selected, role = Role.Checkbox, onValueChange = { onClick() })
                }
            ).padding(horizontal = 14.dp, vertical = 10.dp),
    )
}
