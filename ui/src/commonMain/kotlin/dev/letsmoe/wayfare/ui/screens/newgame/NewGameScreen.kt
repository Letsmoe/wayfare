package dev.letsmoe.wayfare.ui.screens.newgame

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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import dev.letsmoe.wayfare.games.BuiltInGame
import dev.letsmoe.wayfare.games.BuiltInGames
import dev.letsmoe.wayfare.session.model.LatLon
import dev.letsmoe.wayfare.ui.components.ColorDot
import dev.letsmoe.wayfare.ui.components.DetailTopBar
import dev.letsmoe.wayfare.ui.components.PageScaffold
import dev.letsmoe.wayfare.ui.components.PrimaryButton
import dev.letsmoe.wayfare.ui.components.SecondaryButton
import dev.letsmoe.wayfare.ui.components.SurfaceCard
import dev.letsmoe.wayfare.ui.components.WayfareTextField
import dev.letsmoe.wayfare.ui.icons.WayfareIcons
import dev.letsmoe.wayfare.ui.theme.TeamPalette
import dev.letsmoe.wayfare.ui.theme.WayfareTheme

/**
 * Creating a game takes three pages, each its own destination so the system back button goes one
 * page back: pick the rules ([NewGameGamePage]), set them up ([NewGameSetupPage]) and name the
 * teams ([NewGameTeamsPage]). They share one [NewGameViewModel].
 */
@Composable
fun NewGameGamePage(
    viewModel: NewGameViewModel,
    onBack: () -> Unit,
    onPicked: () -> Unit,
) {
    PageScaffold(topBar = { DetailTopBar("New game", onBack) }) {
        item {
            Text(
                "What do you want to play?",
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.padding(vertical = 8.dp),
            )
        }
        items(BuiltInGames.all.size) { index ->
            val game = BuiltInGames.all[index]
            GameCard(
                game,
                onClick = {
                    viewModel.pickGame(game)
                    onPicked()
                },
            )
        }
    }
}

@Composable
private fun GameCard(
    game: BuiltInGame,
    onClick: () -> Unit,
) {
    SurfaceCard(Modifier.fillMaxWidth(), onClick = onClick) {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(gameIcon(game), contentDescription = null, modifier = Modifier.size(32.dp), tint = WayfareTheme.colors.accent)
            Column(Modifier.weight(1f)) {
                Text(game.name, style = MaterialTheme.typography.titleLarge)
                Text(game.tagline, style = MaterialTheme.typography.bodyMedium, color = WayfareTheme.colors.textMuted)
            }
        }
    }
}

/** The icon that stands for a built-in game. */
fun gameIcon(game: BuiltInGame): ImageVector =
    when (game) {
        BuiltInGames.hideAndSeek -> WayfareIcons.Seek
        BuiltInGames.claimTheMap -> WayfareIcons.Map
        BuiltInGames.race -> WayfareIcons.Flag
        else -> WayfareIcons.Grid
    }

/** The second page: the game's own setup form. */
@Composable
fun NewGameSetupPage(
    viewModel: NewGameViewModel,
    myLocation: LatLon?,
    onBack: () -> Unit,
    onContinue: () -> Unit,
) {
    val state by viewModel.state.collectAsState()
    val game = state.game
    if (game == null) {
        // The page was restored without the choice of game (the process was recreated): start over.
        LaunchedEffect(Unit) { onBack() }
        return
    }
    PageScaffold(
        topBar = { DetailTopBar(game.name, onBack) },
        bottomBar = {
            PrimaryButton(
                "Continue",
                onClick = onContinue,
                enabled = state.canContinue,
                modifier = Modifier.fillMaxWidth().padding(8.dp),
            )
        },
    ) {
        item {
            when (game) {
                BuiltInGames.hideAndSeek -> HideAndSeekForm(state, myLocation, viewModel)
                BuiltInGames.claimTheMap -> ClaimTheMapForm(state, myLocation, viewModel)
                BuiltInGames.race -> RaceForm(state, myLocation, viewModel)
                else -> BingoForm(state, viewModel)
            }
        }
    }
}

/** The last page: the teams, and the button that creates the game. */
@Composable
fun NewGameTeamsPage(
    viewModel: NewGameViewModel,
    onBack: () -> Unit,
    onCreated: (gameId: String) -> Unit,
) {
    val state by viewModel.state.collectAsState()
    PageScaffold(
        topBar = { DetailTopBar("Teams", onBack) },
        bottomBar = {
            PrimaryButton(
                "Create game",
                onClick = { viewModel.create(onCreated) },
                enabled = TeamDrafts.hasDistinctNames(state.teams),
                loading = state.creating,
                modifier = Modifier.fillMaxWidth().padding(8.dp),
            )
        },
    ) {
        item {
            Text(
                "Players pick a team in the lobby. Between ${TeamDrafts.MIN_TEAMS} and ${TeamDrafts.MAX_TEAMS} teams.",
                style = MaterialTheme.typography.bodyMedium,
                color = WayfareTheme.colors.textMuted,
            )
        }
        items(state.teams.size, key = { state.teams[it].id }) { index ->
            val team = state.teams[index]
            TeamRow(
                name = team.name,
                colorIndex = index,
                hex = team.color,
                canRemove = TeamDrafts.canRemove(state.teams),
                onRename = { viewModel.renameTeam(team.id, it) },
                onRemove = { viewModel.removeTeam(team.id) },
            )
        }
        item {
            if (TeamDrafts.canAdd(state.teams)) {
                SecondaryButton("Add a team", onClick = viewModel::addTeam, icon = WayfareIcons.Add, modifier = Modifier.fillMaxWidth())
            }
        }
        if (!TeamDrafts.hasDistinctNames(state.teams)) {
            item { Text("Two teams have the same name.", color = MaterialTheme.colorScheme.error) }
        }
        state.error?.let { error -> item { Text(error, color = MaterialTheme.colorScheme.error) } }
    }
}

@Composable
private fun TeamRow(
    name: String,
    colorIndex: Int,
    hex: String?,
    canRemove: Boolean,
    onRename: (String) -> Unit,
    onRemove: () -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        ColorDot(TeamPalette.resolve(hex, colorIndex), size = 20.dp)
        WayfareTextField(value = name, onValueChange = onRename, label = "Team name", modifier = Modifier.weight(1f))
        if (canRemove) {
            IconButton(onClick = onRemove) { Icon(WayfareIcons.Remove, contentDescription = "Remove team") }
        }
    }
}
