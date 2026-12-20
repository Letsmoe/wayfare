package dev.letsmoe.wayfare.ui.widgets

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.letsmoe.wayfare.session.model.GameScreen
import dev.letsmoe.wayfare.session.model.ScoreRow
import dev.letsmoe.wayfare.session.model.ScoreUnit
import dev.letsmoe.wayfare.session.model.Widget
import dev.letsmoe.wayfare.ui.components.SurfaceCard
import dev.letsmoe.wayfare.ui.components.TeamLabel
import dev.letsmoe.wayfare.ui.format.formatScore
import dev.letsmoe.wayfare.ui.theme.WayfareTheme
import dev.letsmoe.wayfare.ui.theme.teamColor

/** Teams in the order the game lists them, with their score: points, or times as `h:mm:ss`. */
@Composable
fun ScoreboardWidget(
    widget: Widget.Scoreboard,
    screen: GameScreen,
) {
    SurfaceCard(Modifier.fillMaxWidth()) {
        Text(widget.title ?: "Scores", style = MaterialTheme.typography.titleMedium)
        Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            widget.rows.forEachIndexed { index, row ->
                ScoreLine(index + 1, row, widget.unit == ScoreUnit.Milliseconds, screen)
            }
        }
    }
}

@Composable
private fun ScoreLine(
    rank: Int,
    row: ScoreRow,
    milliseconds: Boolean,
    screen: GameScreen,
) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("$rank", style = MaterialTheme.typography.titleMedium, color = WayfareTheme.colors.textDim, modifier = Modifier.width(20.dp))
        Column(Modifier.weight(1f)) {
            TeamLabel(screen.teamName(row.team), screen.teamColor(row.team))
            row.detail?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = WayfareTheme.colors.textMuted) }
        }
        Text(formatScore(row.score, milliseconds), style = MaterialTheme.typography.titleLarge)
    }
}
