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
import dev.letsmoe.wayfare.ui.components.SegmentedChoice
import dev.letsmoe.wayfare.ui.components.glassSurface
import dev.letsmoe.wayfare.ui.icons.WayfareIcons
import dev.letsmoe.wayfare.ui.map.GameMap
import dev.letsmoe.wayfare.ui.theme.Canvas

/**
 * A full-screen map on which the player outlines the play area with a finger: one stroke around
 * the area, which closes itself. A switch toggles between drawing and moving the map, as one
 * finger cannot do both. Each new stroke replaces the outline; "Undo" brings the one before back.
 * Closing the dialog throws the changes away; [onDone] gets the finished outline.
 *
 * @param start the outline to begin with, the one drawn before.
 * @param fallbackCenter where the map looks while there is no outline to frame.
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
    var earlier by remember { mutableStateOf(emptyList<Outline>()) }
    // Start with the pen for a new outline, and with moving the map to look at an existing one.
    var pen by remember { mutableStateOf(!start.isComplete) }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Canvas)) {
            GameMap(
                scene = outlineScene(outline, me = myLocation),
                modifier = Modifier.fillMaxSize(),
                // Frame the outline drawn before once, then leave the camera to the player.
                fitKey = Unit,
                fallbackCenter = fallbackCenter ?: myLocation,
                onStroke =
                    if (pen) {
                        { line ->
                            val drawn = Outline(line)
                            // A slip of the finger (a dot or a short dash) does not wipe out the outline.
                            if (drawn.isComplete) {
                                earlier = earlier + outline
                                outline = drawn
                            }
                        }
                    } else {
                        null
                    },
            )
            DrawTopBar(onDismiss, Modifier.align(Alignment.TopCenter))
            DrawBottomBar(
                outline = outline,
                pen = pen,
                onPenChange = { pen = it },
                canUndo = earlier.isNotEmpty(),
                onUndo = {
                    outline = earlier.last()
                    earlier = earlier.dropLast(1)
                },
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
    pen: Boolean,
    onPenChange: (Boolean) -> Unit,
    canUndo: Boolean,
    onUndo: () -> Unit,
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
            drawHint(outline, pen),
            style = MaterialTheme.typography.bodySmall,
            color = Color.White.copy(alpha = 0.7f),
        )
        SegmentedChoice(
            options = listOf("Draw", "Move map"),
            selectedIndex = if (pen) 0 else 1,
            onSelect = { onPenChange(it == 0) },
        )
        SecondaryButton("Undo", onClick = onUndo, enabled = canUndo, icon = WayfareIcons.Undo, modifier = Modifier.fillMaxWidth())
        PrimaryButton("Done", onClick = onDone, enabled = outline.isComplete, icon = WayfareIcons.Check, modifier = Modifier.fillMaxWidth())
    }
}

/** What to do next, for the line above the buttons. */
internal fun drawHint(
    outline: Outline,
    pen: Boolean,
): String =
    when {
        !pen -> "Drag to move the map, pinch to zoom. Switch to Draw to outline the area."
        !outline.isComplete -> "Draw around the play area in one stroke. The ends join up by themselves."
        else -> "Draw again to replace the outline, or press Done."
    }
