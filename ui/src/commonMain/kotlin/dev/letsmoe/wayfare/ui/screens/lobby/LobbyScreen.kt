package dev.letsmoe.wayfare.ui.screens.lobby

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.letsmoe.wayfare.session.TeamDraft
import dev.letsmoe.wayfare.session.model.GameScreen
import dev.letsmoe.wayfare.session.model.PlayerInfo
import dev.letsmoe.wayfare.session.model.TeamInfo
import dev.letsmoe.wayfare.ui.components.DetailTopBar
import dev.letsmoe.wayfare.ui.components.PageScaffold
import dev.letsmoe.wayfare.ui.components.PrimaryButton
import dev.letsmoe.wayfare.ui.components.SecondaryButton
import dev.letsmoe.wayfare.ui.components.SurfaceCard
import dev.letsmoe.wayfare.ui.components.TeamLabel
import dev.letsmoe.wayfare.ui.components.TextInputDialog
import dev.letsmoe.wayfare.ui.icons.WayfareIcons
import dev.letsmoe.wayfare.ui.platform.Platform
import dev.letsmoe.wayfare.ui.platform.QrCode
import dev.letsmoe.wayfare.ui.screens.game.ConnectionIndicator
import dev.letsmoe.wayfare.ui.screens.game.GameViewModel
import dev.letsmoe.wayfare.ui.theme.WayfareTheme
import dev.letsmoe.wayfare.ui.theme.colorAt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

private val QrSize = 220.dp

/**
 * Before the game starts: who is in which team, the invite for friends to scan or share, and the
 * button that starts the game. The creator can rename teams.
 */
@Composable
fun LobbyContent(
    screen: GameScreen,
    viewModel: GameViewModel,
    platform: Platform,
    snackbar: SnackbarHostState,
    onBack: () -> Unit,
) {
    val session = viewModel.session
    val scope = rememberCoroutineScope()
    var starting by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<TeamInfo?>(null) }
    val isCreator = screen.creator == screen.me

    PageScaffold(
        topBar = { DetailTopBar(screen.gameName, onBack) { ConnectionIndicator(screen.connection) } },
        snackbarHostState = snackbar,
        bottomBar = { StartButton(starting) { start(viewModel, scope) { starting = it } } },
    ) {
        item {
            Text("Lobby", style = MaterialTheme.typography.headlineMedium)
            Text(
                "Pick a team, and invite your friends. The game starts when someone presses Start.",
                style = MaterialTheme.typography.bodyMedium,
                color = WayfareTheme.colors.textMuted,
            )
        }
        items(screen.teams.size, key = { screen.teams[it].id }) { index ->
            val team = screen.teams[index]
            TeamCard(
                team = team,
                index = index,
                members = screen.players.filter { it.team == team.id },
                isMine = screen.myTeam == team.id,
                canRename = isCreator,
                onJoin = { scope.launch { session.pickTeam(team.id) } },
                onRename = { renaming = team },
            )
        }
        val unassigned = screen.players.filter { player -> screen.teams.none { it.id == player.team } }
        if (unassigned.isNotEmpty()) item { UnassignedCard(unassigned) }
        item { InviteCard(session.invite.webLink, session.invite.code, platform) }
    }

    renaming?.let { team ->
        TextInputDialog(
            title = "Rename team",
            initial = team.name,
            label = "Team name",
            onSave = { name ->
                renaming = null
                val drafts = screen.teams.map { other -> other.toDraft(if (other.id == team.id) name else null) }
                scope.launch { session.setTeams(drafts) }
            },
            onDismiss = { renaming = null },
        )
    }
}

/** Starts the game; a refusal is shown as a message by [GameViewModel.report]. */
private fun start(
    viewModel: GameViewModel,
    scope: CoroutineScope,
    setStarting: (Boolean) -> Unit,
) {
    scope.launch {
        setStarting(true)
        viewModel.report { viewModel.session.start() }
        setStarting(false)
    }
}

@Composable
private fun StartButton(
    starting: Boolean,
    onClick: () -> Unit,
) {
    PrimaryButton("Start game", onClick = onClick, loading = starting, modifier = Modifier.fillMaxWidth().padding(8.dp))
}

private fun TeamInfo.toDraft(newName: String?): TeamDraft = TeamDraft(id, newName ?: name, color)

@Composable
private fun TeamCard(
    team: TeamInfo,
    index: Int,
    members: List<PlayerInfo>,
    isMine: Boolean,
    canRename: Boolean,
    onJoin: () -> Unit,
    onRename: () -> Unit,
) {
    SurfaceCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TeamLabel(team.name, team.colorAt(index), Modifier.weight(1f))
            if (canRename) {
                IconButton(onClick = onRename) { Icon(WayfareIcons.Edit, contentDescription = "Rename team") }
            }
        }
        Column(Modifier.padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (members.isEmpty()) {
                Text("Nobody yet", style = MaterialTheme.typography.bodyMedium, color = WayfareTheme.colors.textDim)
            }
            members.forEach { Text(it.name, style = MaterialTheme.typography.bodyLarge) }
        }
        if (isMine) {
            Text("You are in this team", style = MaterialTheme.typography.labelLarge, color = WayfareTheme.colors.accent)
        } else {
            SecondaryButton("Join this team", onClick = onJoin, icon = WayfareIcons.Team)
        }
    }
}

@Composable
private fun UnassignedCard(players: List<PlayerInfo>) {
    SurfaceCard(Modifier.fillMaxWidth()) {
        Text("Not in a team yet", style = MaterialTheme.typography.titleSmall, color = WayfareTheme.colors.textMuted)
        players.forEach { Text(it.name, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(top = 4.dp)) }
    }
}

/** The invite: a QR code a friend can scan, and buttons to send the link another way. */
@Composable
private fun InviteCard(
    link: String,
    code: String,
    platform: Platform,
) {
    SurfaceCard(Modifier.fillMaxWidth()) {
        Text("Invite friends", style = MaterialTheme.typography.titleMedium)
        Column(
            Modifier.fillMaxWidth().padding(vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            QrCode(link, Modifier.widthIn(max = QrSize))
            Text(code, style = MaterialTheme.typography.bodySmall, color = WayfareTheme.colors.textDim)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SecondaryButton("Share", onClick = { platform.share(link) }, icon = WayfareIcons.Share, modifier = Modifier.weight(1f))
            SecondaryButton("Copy", onClick = { platform.copyToClipboard(link) }, icon = WayfareIcons.Copy, modifier = Modifier.weight(1f))
        }
    }
}
