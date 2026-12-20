package dev.letsmoe.wayfare.ui.widgets

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.letsmoe.wayfare.session.model.BingoCell
import dev.letsmoe.wayfare.session.model.GameScreen
import dev.letsmoe.wayfare.session.model.Widget
import dev.letsmoe.wayfare.ui.theme.Border
import dev.letsmoe.wayfare.ui.theme.teamColor
import dev.letsmoe.wayfare.ui.theme.Surface as SurfaceColor

/** A size x size board; a cell a team has taken is filled with that team's colour. */
@Composable
fun BingoWidget(
    widget: Widget.Bingo,
    screen: GameScreen,
) {
    val size = widget.size.coerceAtLeast(1)
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(CELL_GAP)) {
        for (row in 0 until size) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(CELL_GAP)) {
                for (column in 0 until size) {
                    val cell = widget.cells.getOrNull(row * size + column)
                    Box(Modifier.weight(1f).aspectRatio(1f)) { if (cell != null) BingoSquare(cell, screen, size) }
                }
            }
        }
    }
}

@Composable
private fun BingoSquare(
    cell: BingoCell,
    screen: GameScreen,
    boardSize: Int,
) {
    val owner = cell.owner
    val ownerColor = owner?.let { screen.teamColor(it) }
    var showing by remember { mutableStateOf(false) }
    Surface(
        onClick = { showing = true },
        shape = RoundedCornerShape(12.dp),
        color = ownerColor?.copy(alpha = 0.38f) ?: SurfaceColor,
        border = BorderStroke(if (ownerColor != null) 2.dp else 1.dp, ownerColor ?: Border),
        modifier = Modifier.fillMaxWidth().aspectRatio(1f),
    ) {
        Box(Modifier.padding(4.dp), contentAlignment = Alignment.Center) {
            Text(
                cell.text,
                // Small boards have room for bigger text.
                style = if (boardSize <= SMALL_BOARD) MaterialTheme.typography.bodySmall else MaterialTheme.typography.labelMedium,
                textAlign = TextAlign.Center,
                maxLines = MAX_LINES,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
    if (showing) {
        AlertDialog(
            onDismissRequest = { showing = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            title = { Text(cell.text) },
            text = { Text(if (owner != null) "Taken by ${screen.teamName(owner)}." else "Nobody has this one yet.") },
            confirmButton = { TextButton(onClick = { showing = false }) { Text("Close") } },
        )
    }
}

private val CELL_GAP = 6.dp
private const val SMALL_BOARD = 3
private const val MAX_LINES = 5
