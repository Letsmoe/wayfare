package dev.letsmoe.wayfare.ui.map

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.letsmoe.wayfare.session.model.LatLon
import dev.letsmoe.wayfare.ui.components.glassSurface
import dev.letsmoe.wayfare.ui.icons.WayfareIcons
import dev.letsmoe.wayfare.ui.theme.Canvas

/**
 * A map over the whole screen that can be panned and zoomed. Maps inside a scrolling page cannot be
 * touched, because the map would steal the page's scrolling; this is where they are explored.
 */
@Composable
fun FullScreenMapDialog(
    title: String,
    scene: MapScene,
    fitKey: Any?,
    fallbackCenter: LatLon?,
    onDismiss: () -> Unit,
) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Canvas)) {
            GameMap(scene, Modifier.fillMaxSize(), fitKey = fitKey, fallbackCenter = fallbackCenter)
            Row(
                modifier =
                    Modifier
                        .align(Alignment.TopCenter)
                        .statusBarsPadding()
                        .padding(12.dp)
                        .fillMaxWidth()
                        .glassSurface()
                        .padding(start = 4.dp, end = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onDismiss) { Icon(WayfareIcons.Close, contentDescription = "Close") }
                Text(title, style = MaterialTheme.typography.titleMedium)
            }
        }
    }
}
