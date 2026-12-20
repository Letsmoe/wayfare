package dev.letsmoe.wayfare.ui.widgets

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.letsmoe.wayfare.session.model.CardItem
import dev.letsmoe.wayfare.session.model.Widget
import dev.letsmoe.wayfare.ui.components.Chip
import dev.letsmoe.wayfare.ui.components.FloatingSheet
import dev.letsmoe.wayfare.ui.components.PrimaryButton
import dev.letsmoe.wayfare.ui.components.SecondaryButton
import dev.letsmoe.wayfare.ui.components.SurfaceCard
import dev.letsmoe.wayfare.ui.theme.Danger
import dev.letsmoe.wayfare.ui.theme.Success
import dev.letsmoe.wayfare.ui.theme.TeamPalette
import dev.letsmoe.wayfare.ui.theme.TextMuted
import dev.letsmoe.wayfare.ui.theme.Warning
import dev.letsmoe.wayfare.ui.theme.WayfareTheme

private val CardWidth = 148.dp
private val CardHeight = 196.dp

/**
 * The colour of a card kind. Known kinds of the built-in games have fixed colours; any other kind
 * gets a stable palette colour of its own, so custom games need no configuration.
 */
fun cardKindColor(kind: String?): Color =
    when (kind) {
        null -> TextMuted
        "curse" -> Danger
        "power" -> Color(0xFFB69CFF)
        "time" -> Warning
        "success" -> Success
        "warning" -> Warning
        "find" -> TeamPalette.colorAt(0)
        "physical" -> TeamPalette.colorAt(1)
        "social" -> TeamPalette.colorAt(2)
        "photo" -> TeamPalette.colorAt(3)
        else -> TeamPalette.colorAt(kind.sumOf { it.code })
    }

/** The player's cards in a horizontal row; tapping one opens it with its actions. */
@Composable
fun HandWidget(
    widget: Widget.Hand,
    context: GameContext,
) {
    var open by remember { mutableStateOf<String?>(null) }
    val runner = rememberActionRunner(context)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val limit = widget.limit?.let { " (${widget.cards.size}/$it)" }.orEmpty()
        Text(
            (widget.title ?: "Your cards") + limit,
            style = MaterialTheme.typography.titleMedium,
        )
        if (widget.cards.isEmpty()) {
            Text("No cards yet.", style = MaterialTheme.typography.bodyMedium, color = WayfareTheme.colors.textMuted)
        } else {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                items(widget.cards, key = { it.uid }) { card -> HandCard(card, onClick = { open = card.uid }) }
            }
        }
    }
    // Look the card up again so the sheet follows the game when the hand changes under it.
    widget.cards.firstOrNull { it.uid == open }?.let { card ->
        CardSheet(card, runner, onDismiss = { open = null })
    }
    runner.Host()
}

@Composable
private fun HandCard(
    card: CardItem,
    onClick: () -> Unit,
) {
    val color = cardKindColor(card.kind)
    SurfaceCard(Modifier.width(CardWidth).height(CardHeight), onClick = onClick, contentPadding = 0) {
        Box(Modifier.fillMaxWidth().background(color.copy(alpha = 0.22f)).padding(horizontal = 12.dp, vertical = 8.dp)) {
            Text(
                (card.kind ?: "Card").replaceFirstChar(Char::uppercase),
                style = MaterialTheme.typography.labelMedium,
                color = color,
            )
        }
        Column(Modifier.padding(12.dp)) {
            Text(card.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                card.text,
                style = MaterialTheme.typography.bodySmall,
                color = WayfareTheme.colors.textMuted,
                maxLines = 5,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}

/** A card in full, with a button for each of its actions. */
@Composable
private fun CardSheet(
    card: CardItem,
    runner: ActionRunner,
    onDismiss: () -> Unit,
) {
    FloatingSheet(onDismiss) { dismiss ->
        Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            card.kind?.let { Chip(it.replaceFirstChar(Char::uppercase), cardKindColor(it)) }
            Text(card.title, style = MaterialTheme.typography.headlineSmall)
            Text(card.text, style = MaterialTheme.typography.bodyLarge, color = WayfareTheme.colors.textMuted)
            card.actions.forEachIndexed { index, action ->
                val start = {
                    // Close the card first: the form or dialog of the action opens on its own.
                    dismiss()
                    runner.start(action)
                }
                if (index == 0) {
                    PrimaryButton(action.label, onClick = start, enabled = !runner.busy, modifier = Modifier.fillMaxWidth())
                } else {
                    SecondaryButton(action.label, onClick = start, enabled = !runner.busy, modifier = Modifier.fillMaxWidth())
                }
            }
            Box(Modifier.padding(bottom = 8.dp))
        }
    }
}
