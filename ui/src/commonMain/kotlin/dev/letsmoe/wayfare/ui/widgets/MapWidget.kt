package dev.letsmoe.wayfare.ui.widgets

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import dev.letsmoe.wayfare.session.model.Widget
import dev.letsmoe.wayfare.ui.components.glassSurface
import dev.letsmoe.wayfare.ui.icons.WayfareIcons
import dev.letsmoe.wayfare.ui.map.FullScreenMapDialog
import dev.letsmoe.wayfare.ui.map.GameMap
import dev.letsmoe.wayfare.ui.map.mapSceneOf

private val InlineMapHeight = 260.dp

/**
 * The game's map with its zones, markers, and live players. Inline it is a preview that scrolls with
 * the page; tapping it opens the same scene full screen to explore.
 */
@Composable
fun MapWidget(
    widget: Widget.Map,
    context: GameContext,
) {
    var expanded by remember { mutableStateOf(false) }
    val scene = mapSceneOf(widget, context.screen, context.positions, context.myLocation)
    // Frame the map again only when the zones change, not each time a player moves.
    val fitKey = widget.zones
    Box(
        Modifier
            .fillMaxWidth()
            .height(InlineMapHeight)
            .clip(RoundedCornerShape(20.dp))
            .clickable { expanded = true },
    ) {
        GameMap(
            scene,
            Modifier.fillMaxWidth().height(InlineMapHeight),
            interactive = false,
            fitKey = fitKey,
            fallbackCenter = context.myLocation,
        )
        Row(
            Modifier
                .align(Alignment.TopEnd)
                .padding(10.dp)
                .glassSurface(alpha = 0.85f)
                .padding(horizontal = 10.dp, vertical = 6.dp),
        ) {
            Icon(WayfareIcons.Map, contentDescription = null, modifier = Modifier.padding(end = 6.dp))
            Text("Open map", style = MaterialTheme.typography.labelMedium)
        }
    }
    if (expanded) {
        FullScreenMapDialog("Map", scene, fitKey, context.myLocation, onDismiss = { expanded = false })
    }
}
