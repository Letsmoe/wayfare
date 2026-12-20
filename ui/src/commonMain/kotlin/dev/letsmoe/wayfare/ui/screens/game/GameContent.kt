package dev.letsmoe.wayfare.ui.screens.game

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.letsmoe.wayfare.session.model.FeedEntry
import dev.letsmoe.wayfare.session.model.GameScreen
import dev.letsmoe.wayfare.session.model.Phase
import dev.letsmoe.wayfare.session.model.SharePolicy
import dev.letsmoe.wayfare.session.model.Widget
import dev.letsmoe.wayfare.ui.components.DetailTopBar
import dev.letsmoe.wayfare.ui.components.PageScaffold
import dev.letsmoe.wayfare.ui.components.SecondaryButton
import dev.letsmoe.wayfare.ui.components.SurfaceCard
import dev.letsmoe.wayfare.ui.format.formatAgo
import dev.letsmoe.wayfare.ui.icons.WayfareIcons
import dev.letsmoe.wayfare.ui.platform.PermissionState
import dev.letsmoe.wayfare.ui.platform.Platform
import dev.letsmoe.wayfare.ui.theme.TextMuted
import dev.letsmoe.wayfare.ui.theme.WayfareTheme
import dev.letsmoe.wayfare.ui.theme.teamColor
import dev.letsmoe.wayfare.ui.widgets.GameContext
import dev.letsmoe.wayfare.ui.widgets.rememberNowMillis
import dev.letsmoe.wayfare.ui.widgets.widgetItems

/** How many feed entries to show under the widgets. */
private const val FEED_LIMIT = 30

/** A running or finished game: banners, the game's own widgets in order, then the feed. */
@Composable
fun GameContent(
    screen: GameScreen,
    viewModel: GameViewModel,
    platform: Platform,
    snackbar: SnackbarHostState,
    onBack: () -> Unit,
) {
    val positions by viewModel.session.positions.collectAsState()
    val here by platform.currentLocation.collectAsState()
    val permission by platform.locationPermission.collectAsState()
    val busy by viewModel.busy.collectAsState()
    val context = GameContext(screen, positions, here, viewModel, busy > 0)
    PageScaffold(
        topBar = { DetailTopBar(screen.gameName, onBack) { ConnectionIndicator(screen.connection) } },
        snackbarHostState = snackbar,
    ) {
        if (screen.corrections.isNotEmpty()) item { CorrectionsBanner(screen.corrections) }
        if (permission != PermissionState.Granted && needsLocation(screen)) {
            item { LocationBanner(onAllow = platform::requestLocationPermission) }
        }
        if (screen.phase == Phase.Finished) item { ResultCard(screen) }
        widgetItems(screen.widgets, context)
        feedItems(screen.feed)
    }
}

/** Whether the game uses this phone's position: it shares it, or one of its actions reads it. */
private fun needsLocation(screen: GameScreen): Boolean =
    screen.share.mode != SharePolicy.Mode.Hidden ||
        screen.widgets.any { widget -> widget is Widget.Actions && widget.actions.any { it.needsLocation } }

/** Late events rewrote the past: say what changed, so a score that moved is not a mystery. */
@Composable
private fun CorrectionsBanner(corrections: List<String>) {
    var dismissed by remember(corrections) { mutableStateOf(false) }
    if (dismissed) return
    SurfaceCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(WayfareIcons.Warning, contentDescription = null, tint = WayfareTheme.colors.warning, modifier = Modifier.size(22.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("The game history changed", style = MaterialTheme.typography.titleSmall)
                corrections.forEach { Text(it, style = MaterialTheme.typography.bodyMedium, color = WayfareTheme.colors.textMuted) }
            }
            IconButton(onClick = { dismissed = true }, modifier = Modifier.size(24.dp)) {
                Icon(WayfareIcons.Close, contentDescription = "Dismiss", modifier = Modifier.size(18.dp))
            }
        }
    }
}

@Composable
private fun LocationBanner(onAllow: () -> Unit) {
    SurfaceCard(Modifier.fillMaxWidth()) {
        Text("Wayfare needs your location", style = MaterialTheme.typography.titleSmall)
        Text(
            "Your team and the rules of this game use your position. It is shared only as the game says.",
            style = MaterialTheme.typography.bodyMedium,
            color = WayfareTheme.colors.textMuted,
            modifier = Modifier.padding(vertical = 8.dp),
        )
        SecondaryButton("Allow location", onClick = onAllow, icon = WayfareIcons.Locate)
    }
}

/** The end of a game: the winning team in its own colour. */
@Composable
private fun ResultCard(screen: GameScreen) {
    val winner = screen.result?.winner
    SurfaceCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Icon(
                WayfareIcons.Trophy,
                contentDescription = null,
                tint = if (winner != null) screen.teamColor(winner) else TextMuted,
                modifier = Modifier.size(40.dp),
            )
            Column {
                Text("Game over", style = MaterialTheme.typography.labelLarge, color = WayfareTheme.colors.textMuted)
                if (winner != null) {
                    Text(screen.teamName(winner), style = MaterialTheme.typography.headlineSmall, color = screen.teamColor(winner))
                    Text("wins", style = MaterialTheme.typography.bodyMedium, color = WayfareTheme.colors.textMuted)
                } else {
                    Text("No winner", style = MaterialTheme.typography.headlineSmall)
                }
            }
        }
    }
}

private fun LazyListScope.feedItems(feed: List<FeedEntry>) {
    if (feed.isEmpty()) return
    item {
        Text("Activity", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
    }
    val recent = feed.sortedByDescending { it.time }.take(FEED_LIMIT)
    items(recent.size, key = { "feed-${recent[it].id}" }) { index -> FeedRow(recent[index]) }
}

@Composable
private fun FeedRow(entry: FeedEntry) {
    val now = rememberNowMillis()
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f)) {
            entry.title?.let { Text(it, style = MaterialTheme.typography.titleSmall) }
            Text(entry.text, style = MaterialTheme.typography.bodyMedium, color = WayfareTheme.colors.textMuted)
        }
        Text(formatAgo(now - entry.time), style = MaterialTheme.typography.bodySmall, color = WayfareTheme.colors.textDim)
    }
}
