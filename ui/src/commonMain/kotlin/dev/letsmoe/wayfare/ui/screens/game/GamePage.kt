package dev.letsmoe.wayfare.ui.screens.game

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.letsmoe.wayfare.session.Wayfare
import dev.letsmoe.wayfare.session.model.Phase
import dev.letsmoe.wayfare.ui.components.DetailTopBar
import dev.letsmoe.wayfare.ui.components.LoadingBlock
import dev.letsmoe.wayfare.ui.platform.Platform
import dev.letsmoe.wayfare.ui.screens.lobby.LobbyContent
import kotlinx.coroutines.flow.collectLatest

/**
 * One game: its lobby until it starts, then the screen its rules draw. The session may not have
 * loaded the game's events yet, so the first moments show a spinner.
 */
@Composable
fun GamePage(
    gameId: String,
    wayfare: Wayfare,
    platform: Platform,
    onBack: () -> Unit,
) {
    val viewModel = viewModel(key = "game-$gameId") { GameViewModel(wayfare.session(gameId), platform) }
    val screen by viewModel.session.screen.collectAsState()
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(viewModel) {
        // A new message replaces the one still showing, so an old one never hides a fresh refusal.
        viewModel.messages.collectLatest { snackbar.showSnackbar(it) }
    }
    val current = screen
    when {
        current == null || current.phase == Phase.New -> {
            Box(Modifier.fillMaxSize()) {
                DetailTopBar("Game", onBack, Modifier.align(Alignment.TopStart))
                LoadingBlock("Waiting for the game to arrive...", Modifier.align(Alignment.Center))
            }
        }

        current.phase == Phase.Lobby -> {
            LobbyContent(current, viewModel, platform, snackbar, onBack)
        }

        else -> {
            GameContent(current, viewModel, platform, snackbar, onBack)
        }
    }
}
