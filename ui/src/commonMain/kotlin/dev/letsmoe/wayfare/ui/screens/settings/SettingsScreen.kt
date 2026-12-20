package dev.letsmoe.wayfare.ui.screens.settings

import androidx.compose.foundation.layout.Arrangement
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
import dev.letsmoe.wayfare.session.Wayfare
import dev.letsmoe.wayfare.ui.components.DetailTopBar
import dev.letsmoe.wayfare.ui.components.PageScaffold
import dev.letsmoe.wayfare.ui.components.SecondaryButton
import dev.letsmoe.wayfare.ui.components.SettingsNavigationRow
import dev.letsmoe.wayfare.ui.components.SettingsSection
import dev.letsmoe.wayfare.ui.components.SurfaceCard
import dev.letsmoe.wayfare.ui.components.TextInputDialog
import dev.letsmoe.wayfare.ui.components.WayfareTextField
import dev.letsmoe.wayfare.ui.icons.WayfareIcons
import dev.letsmoe.wayfare.ui.theme.WayfareTheme
import kotlinx.coroutines.launch

/** Your name, the relays, and the pages about keeping the app alive and about the app. */
@Composable
fun SettingsScreen(
    wayfare: Wayfare,
    onBack: () -> Unit,
    onBatteryGuide: () -> Unit,
    onAbout: () -> Unit,
) {
    val profile by wayfare.profile.collectAsState()
    val relays by wayfare.relays.collectAsState()
    val scope = rememberCoroutineScope()
    var renaming by remember { mutableStateOf(false) }

    PageScaffold(topBar = { DetailTopBar("Settings", onBack) }) {
        item {
            SettingsSection("Profile") {
                SurfaceCard(contentPadding = 4) {
                    SettingsNavigationRow("Your name", profile.name, onClick = { renaming = true })
                }
            }
        }
        item {
            SettingsSection("Relays") {
                RelayEditor(
                    relays = relays,
                    onChange = { scope.launch { wayfare.setRelays(it) } },
                )
            }
        }
        item {
            SettingsSection("This phone") {
                SurfaceCard(contentPadding = 4) {
                    SettingsNavigationRow(
                        "Keep Wayfare running",
                        "Stop your phone from stopping the game in the background",
                        onClick = onBatteryGuide,
                    )
                    SettingsNavigationRow("About Wayfare", "Licences and map data", onClick = onAbout)
                }
            }
        }
    }

    if (renaming) {
        TextInputDialog(
            title = "Your name",
            initial = profile.name,
            label = "Name",
            onSave = {
                renaming = false
                scope.launch { wayfare.setName(it) }
            },
            onDismiss = { renaming = false },
        )
    }
}

/**
 * The relays games are sent through. Adding one needs only its address; the list can always be
 * reset to the defaults.
 */
@Composable
private fun RelayEditor(
    relays: List<String>,
    onChange: (List<String>) -> Unit,
) {
    var draft by remember { mutableStateOf("") }
    val valid = RelayList.normalize(draft) != null
    SurfaceCard {
        relays.forEach { relay ->
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(relay, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                IconButton(onClick = { onChange(RelayList.remove(relays, relay)) }) {
                    Icon(WayfareIcons.Close, contentDescription = "Remove $relay", modifier = Modifier.size(18.dp))
                }
            }
        }
        if (RelayList.isBelowRecommended(relays)) {
            Text(
                "Games work best with at least ${RelayList.RECOMMENDED_MINIMUM} relays: an event counts as sent once two have it.",
                style = MaterialTheme.typography.bodySmall,
                color = WayfareTheme.colors.warning,
                modifier = Modifier.padding(vertical = 8.dp),
            )
        }
        Row(
            Modifier.padding(top = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            WayfareTextField(draft, { draft = it }, label = "Add a relay", modifier = Modifier.weight(1f))
            SecondaryButton(
                "Add",
                enabled = valid,
                onClick = {
                    onChange(RelayList.add(relays, draft))
                    draft = ""
                },
            )
        }
        SecondaryButton(
            "Reset to defaults",
            onClick = { onChange(DefaultRelays) },
            icon = WayfareIcons.Retry,
            modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
        )
    }
}
