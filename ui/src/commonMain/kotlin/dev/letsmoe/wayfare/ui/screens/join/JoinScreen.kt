package dev.letsmoe.wayfare.ui.screens.join

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.letsmoe.wayfare.ui.components.DetailTopBar
import dev.letsmoe.wayfare.ui.components.PageScaffold
import dev.letsmoe.wayfare.ui.components.PrimaryButton
import dev.letsmoe.wayfare.ui.components.SecondaryButton
import dev.letsmoe.wayfare.ui.components.WayfareTextField
import dev.letsmoe.wayfare.ui.icons.WayfareIcons
import dev.letsmoe.wayfare.ui.theme.WayfareTheme

/** Join a game: paste the invite you were sent, or scan the QR code on a friend's phone. */
@Composable
fun JoinScreen(
    viewModel: JoinViewModel,
    onBack: () -> Unit,
    onJoined: (gameId: String) -> Unit,
) {
    val state by viewModel.state.collectAsState()
    PageScaffold(
        topBar = { DetailTopBar("Join a game", onBack) },
        bottomBar = {
            PrimaryButton(
                "Join game",
                onClick = { viewModel.join(onJoined) },
                enabled = state.text.isNotBlank(),
                loading = state.joining,
                modifier = Modifier.fillMaxWidth().padding(8.dp),
            )
        },
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    "Paste the invite link or code, or scan the QR code shown in the lobby of the game.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = WayfareTheme.colors.textMuted,
                )
                WayfareTextField(
                    value = state.text,
                    onValueChange = viewModel::setText,
                    label = "Invite",
                    singleLine = false,
                    minLines = 3,
                    isError = state.error != null,
                    supportingText = state.error,
                    modifier = Modifier.fillMaxWidth(),
                )
                SecondaryButton(
                    "Scan QR code",
                    onClick = { viewModel.scan(onJoined) },
                    icon = WayfareIcons.Scan,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}
