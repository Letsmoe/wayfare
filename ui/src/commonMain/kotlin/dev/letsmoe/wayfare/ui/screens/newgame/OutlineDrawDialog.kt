package dev.letsmoe.wayfare.ui.screens.newgame

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.letsmoe.wayfare.session.model.LatLon
import dev.letsmoe.wayfare.ui.components.PrimaryButton
import dev.letsmoe.wayfare.ui.components.SecondaryButton
import dev.letsmoe.wayfare.ui.components.glassSurface
import dev.letsmoe.wayfare.ui.icons.WayfareIcons
import dev.letsmoe.wayfare.ui.map.GameMap
import dev.letsmoe.wayfare.ui.theme.Canvas

/**
 * A full-screen map on which the player outlines the play area: every tap adds a corner, drawn live
 * as a filled shape. Dragging still pans and pinching still zooms, as the map tells a tap from a
 * drag itself. Closing the dialog throws the changes away; [onDone] gets the finished outline.
 *
 * @param start the corners to begin with, to edit an outline drawn before.
 * @param fallbackCenter where the map looks while there are no corners to frame.
 */
@Composable
fun OutlineDrawDialog(
    start: Outline,
    fallbackCenter: LatLon?,
    myLocation: LatLon?,
    onDone: (Outline) -> Unit,
    onDismiss: () -> Unit,
) {
    var outline by remember { mutableStateOf(start) }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Canvas)) {
            GameMap(
                scene = outlineScene(outline, me = myLocation),
                modifier = Modifier.fillMaxSize(),
                // Frame the corners drawn before once, then leave the camera to the player.
                fitKey = Unit,
                fallbackCenter = fallbackCenter ?: myLocation,
                onTap = { outline = outline.add(it) },
            )
            DrawTopBar(onDismiss, Modifier.align(Alignment.TopCenter))
            DrawBottomBar(
                outline = outline,
                onUndo = { outline = outline.undo() },
                onClear = { outline = outline.clear() },
                onDone = { onDone(outline) },
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
    }
}

@Composable
private fun DrawTopBar(
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier =
            modifier
                .statusBarsPadding()
                .padding(12.dp)
                .fillMaxWidth()
                .glassSurface()
                .padding(start = 4.dp, end = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onClose) { Icon(WayfareIcons.Close, contentDescription = "Close without saving") }
        Text("Draw the play area", style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
private fun DrawBottomBar(
    outline: Outline,
    onUndo: () -> Unit,
    onClear: () -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier =
            modifier
                .navigationBarsPadding()
                // The attribution button sits at the bottom edge; keep the bar clear of it.
                .padding(start = 12.dp, end = 12.dp, bottom = 40.dp)
                .fillMaxWidth()
                .glassSurface()
                .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            drawHint(outline),
            style = MaterialTheme.typography.bodySmall,
            color = Color.White.copy(alpha = 0.7f),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SecondaryButton("Undo last corner", onClick = onUndo, enabled = outline.corners.isNotEmpty(), modifier = Modifier.weight(1f))
            SecondaryButton("Clear", onClick = onClear, enabled = outline.corners.isNotEmpty(), modifier = Modifier.weight(1f))
        }
        PrimaryButton("Done", onClick = onDone, enabled = outline.isComplete, icon = WayfareIcons.Check, modifier = Modifier.fillMaxWidth())
    }
}

/** What to do next, for the line above the buttons. */
internal fun drawHint(outline: Outline): String =
    when {
        outline.corners.isEmpty() -> "Tap the map to place the first corner. Drag to move the map."
        !outline.isComplete -> "${outline.corners.size} of ${Outline.MIN_CORNERS} corners. Keep tapping around the area."
        else -> "${outline.corners.size} corners. Tap to add more, or press Done."
    }
