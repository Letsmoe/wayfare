package dev.letsmoe.wayfare.ui.screens.game

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.letsmoe.wayfare.session.model.ConnectionState
import dev.letsmoe.wayfare.ui.format.formatAgo
import dev.letsmoe.wayfare.ui.icons.WayfareIcons
import dev.letsmoe.wayfare.ui.theme.Danger
import dev.letsmoe.wayfare.ui.theme.Success
import dev.letsmoe.wayfare.ui.theme.Warning
import dev.letsmoe.wayfare.ui.widgets.rememberNowMillis

/** A small icon with the number of connected relays; tapping it explains the details. */
@Composable
fun ConnectionIndicator(
    connection: ConnectionState,
    modifier: Modifier = Modifier,
) {
    var details by remember { mutableStateOf(false) }
    val level = connection.level()
    Row(
        modifier = modifier.clickable { details = true }.padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        val icon = if (level == ConnectionLevel.Offline) WayfareIcons.Offline else WayfareIcons.Online
        Icon(icon, contentDescription = level.label, tint = level.color, modifier = Modifier.size(20.dp))
        Text("${connection.relaysConnected}/${connection.relaysTotal}", style = MaterialTheme.typography.labelMedium, color = level.color)
    }
    if (details) ConnectionDialog(connection, level) { details = false }
}

@Composable
private fun ConnectionDialog(
    connection: ConnectionState,
    level: ConnectionLevel,
    onDismiss: () -> Unit,
) {
    val now = rememberNowMillis()
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        title = { Text(level.label) },
        text = {
            Text(
                buildString {
                    appendLine("Connected to ${connection.relaysConnected} of ${connection.relaysTotal} relays.")
                    if (connection.unsentEvents > 0) appendLine("${connection.unsentEvents} events are waiting to be sent.")
                    connection.lastReceivedAt?.let { appendLine("Last news from the others: ${formatAgo(now - it)}.") }
                    append("Your moves are kept and sent as soon as a relay is reachable.")
                },
            )
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("OK") } },
    )
}
