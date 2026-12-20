package dev.letsmoe.wayfare.ui.screens.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.letsmoe.wayfare.games.BuiltInGames
import dev.letsmoe.wayfare.session.GameSummary
import dev.letsmoe.wayfare.session.Wayfare
import dev.letsmoe.wayfare.ui.components.ConfirmDialog
import dev.letsmoe.wayfare.ui.components.EmptyState
import dev.letsmoe.wayfare.ui.components.PageScaffold
import dev.letsmoe.wayfare.ui.components.PrimaryButton
import dev.letsmoe.wayfare.ui.components.RootTopBar
import dev.letsmoe.wayfare.ui.components.SecondaryButton
import dev.letsmoe.wayfare.ui.components.SurfaceCard
import dev.letsmoe.wayfare.ui.format.formatPhase
import dev.letsmoe.wayfare.ui.icons.WayfareIcons
import dev.letsmoe.wayfare.ui.screens.newgame.gameIcon
import dev.letsmoe.wayfare.ui.theme.WayfareTheme
import kotlinx.coroutines.launch

/** The games on this phone, with the two ways to get a new one: create it or join one. */
@Composable
fun HomeScreen(
    wayfare: Wayfare,
    onOpenGame: (String) -> Unit,
    onNewGame: () -> Unit,
    onJoin: () -> Unit,
    onSettings: () -> Unit,
) {
    val games by wayfare.games.collectAsState()
    val profile by wayfare.profile.collectAsState()
    val scope = rememberCoroutineScope()
    var forgetting by remember { mutableStateOf<GameSummary?>(null) }

    PageScaffold(
        topBar = {
            RootTopBar("Wayfare") {
                IconButton(onClick = onSettings) { Icon(WayfareIcons.Settings, contentDescription = "Settings") }
            }
        },
        bottomBar = {
            Row(Modifier.padding(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PrimaryButton("New game", onClick = onNewGame, icon = WayfareIcons.Add, modifier = Modifier.weight(1f))
                SecondaryButton("Join", onClick = onJoin, icon = WayfareIcons.Link, modifier = Modifier.weight(1f))
            }
        },
    ) {
        item {
            Text(
                "Hi, ${profile.name}",
                style = MaterialTheme.typography.titleMedium,
                color = WayfareTheme.colors.textMuted,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }
        if (games.isEmpty()) {
            item { EmptyState("No games yet", "Start a new game, or join one with an invite from a friend.") }
        }
        items(games.size, key = { games[it].id }) { index ->
            val game = games[index]
            GameRow(game, onClick = { onOpenGame(game.id) }, onForget = { forgetting = game })
        }
    }

    forgetting?.let { game ->
        ConfirmDialog(
            title = "Forget this game?",
            message = "${game.name} is removed from this phone. The other players keep it.",
            confirmLabel = "Forget",
            confirmColor = MaterialTheme.colorScheme.error,
            onConfirm = {
                forgetting = null
                scope.launch { wayfare.removeGame(game.id) }
            },
            onDismiss = { forgetting = null },
        )
    }
}

@Composable
private fun GameRow(
    game: GameSummary,
    onClick: () -> Unit,
    onForget: () -> Unit,
) {
    val type = BuiltInGames.all.firstOrNull { it.id == game.gameType }
    SurfaceCard(Modifier.fillMaxWidth(), onClick = onClick, contentPadding = 12) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (type != null) {
                Icon(gameIcon(type), contentDescription = null, tint = WayfareTheme.colors.accent, modifier = Modifier.size(28.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(game.name, style = MaterialTheme.typography.titleMedium)
                Text(
                    "${type?.name ?: game.gameType} - ${formatPhase(game.phase)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = WayfareTheme.colors.textMuted,
                )
            }
            IconButton(onClick = onForget) {
                Icon(WayfareIcons.Delete, contentDescription = "Forget game", tint = WayfareTheme.colors.textDim)
            }
        }
    }
}
