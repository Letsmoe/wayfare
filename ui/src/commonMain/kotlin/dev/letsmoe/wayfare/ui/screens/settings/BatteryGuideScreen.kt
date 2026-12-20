package dev.letsmoe.wayfare.ui.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.letsmoe.wayfare.ui.components.DetailTopBar
import dev.letsmoe.wayfare.ui.components.PageScaffold
import dev.letsmoe.wayfare.ui.components.PrimaryButton
import dev.letsmoe.wayfare.ui.components.QuietButton
import dev.letsmoe.wayfare.ui.components.SegmentedChoice
import dev.letsmoe.wayfare.ui.components.SurfaceCard
import dev.letsmoe.wayfare.ui.icons.WayfareIcons
import dev.letsmoe.wayfare.ui.platform.Platform
import dev.letsmoe.wayfare.ui.theme.WayfareTheme

/**
 * Why a phone may stop the game when the screen is off, and what to switch off. Starts with the
 * steps for this phone's maker; the tabs show the others.
 */
@Composable
fun BatteryGuideScreen(
    platform: Platform,
    onBack: () -> Unit,
) {
    var selected by remember { mutableStateOf(BatteryGuides.all.indexOf(BatteryGuides.forManufacturer(platform.manufacturer))) }
    val guide = BatteryGuides.all[selected]
    PageScaffold(
        topBar = { DetailTopBar("Keep Wayfare running", onBack) },
        bottomBar = {
            PrimaryButton(
                "Open battery settings",
                onClick = platform::openBatterySettings,
                icon = WayfareIcons.Battery,
                modifier = Modifier.fillMaxWidth().padding(8.dp),
            )
        },
    ) {
        item {
            Text(
                "Many phones stop apps in the background to save battery. If that happens to Wayfare, " +
                    "alerts arrive late or not at all until you open the app. The game itself is never " +
                    "lost: your moves are kept and caught up when the app wakes. Do these steps once on each phone.",
                style = MaterialTheme.typography.bodyMedium,
                color = WayfareTheme.colors.textMuted,
            )
        }
        item { SegmentedChoice(BatteryGuides.all.map { it.tab }, selected, onSelect = { selected = it }) }
        item {
            SurfaceCard(Modifier.fillMaxWidth()) {
                Text(guide.title, style = MaterialTheme.typography.titleMedium)
                guide.steps.forEachIndexed { index, step ->
                    Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(
                            "${index + 1}",
                            style = MaterialTheme.typography.titleMedium,
                            color = WayfareTheme.colors.accent,
                            modifier = Modifier.width(16.dp),
                        )
                        Text(step, style = MaterialTheme.typography.bodyMedium)
                    }
                }
                QuietButton("More on dontkillmyapp.com", onClick = { platform.openUrl(guide.link) }, color = WayfareTheme.colors.accent)
            }
        }
    }
}
