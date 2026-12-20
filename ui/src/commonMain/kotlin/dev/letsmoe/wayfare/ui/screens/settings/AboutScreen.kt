package dev.letsmoe.wayfare.ui.screens.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.letsmoe.wayfare.ui.components.DetailTopBar
import dev.letsmoe.wayfare.ui.components.PageScaffold
import dev.letsmoe.wayfare.ui.components.QuietButton
import dev.letsmoe.wayfare.ui.components.SurfaceCard
import dev.letsmoe.wayfare.ui.platform.Platform
import dev.letsmoe.wayfare.ui.theme.WayfareTheme

/** What Wayfare is made of and under which licences, with links to the full texts. */
@Composable
fun AboutScreen(
    platform: Platform,
    onBack: () -> Unit,
) {
    PageScaffold(topBar = { DetailTopBar("About Wayfare", onBack) }) {
        items(Credits.size) { index ->
            val credit = Credits[index]
            SurfaceCard(Modifier.fillMaxWidth()) {
                Column {
                    Text(credit.name, style = MaterialTheme.typography.titleMedium)
                    Text(credit.license, style = MaterialTheme.typography.labelLarge, color = WayfareTheme.colors.accent)
                    Text(
                        credit.text,
                        style = MaterialTheme.typography.bodyMedium,
                        color = WayfareTheme.colors.textMuted,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                    QuietButton("Open", onClick = { platform.openUrl(credit.url) })
                }
            }
        }
    }
}
