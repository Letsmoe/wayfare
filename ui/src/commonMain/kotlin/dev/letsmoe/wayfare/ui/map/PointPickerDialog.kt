package dev.letsmoe.wayfare.ui.map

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
import dev.letsmoe.wayfare.session.GameSetup
import dev.letsmoe.wayfare.session.model.LatLon
import dev.letsmoe.wayfare.ui.components.PrimaryButton
import dev.letsmoe.wayfare.ui.components.SecondaryButton
import dev.letsmoe.wayfare.ui.components.glassSurface
import dev.letsmoe.wayfare.ui.icons.WayfareIcons
import dev.letsmoe.wayfare.ui.theme.Canvas
import dev.letsmoe.wayfare.ui.theme.Ink

/**
 * A full-screen map on which the player taps to choose a point, such as the centre of a play area
 * or a landmark.
 *
 * @param base what to show besides the chosen point, for orientation.
 * @param previewRadiusMeters if set, a circle of this radius is drawn around the chosen point.
 * @param myLocation enables the "My location" button.
 */
@Composable
fun PointPickerDialog(
    title: String,
    initial: LatLon?,
    onConfirm: (LatLon) -> Unit,
    onDismiss: () -> Unit,
    base: MapScene = MapScene(),
    previewRadiusMeters: Long? = null,
    myLocation: LatLon? = null,
) {
    var picked by remember { mutableStateOf(initial) }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Canvas)) {
            GameMap(
                scene = pickerScene(base, picked, previewRadiusMeters),
                modifier = Modifier.fillMaxSize(),
                fitKey = Unit,
                fallbackCenter = initial ?: myLocation,
                onTap = { picked = it },
            )
            PickerTopBar(title, onDismiss, Modifier.align(Alignment.TopCenter))
            PickerBottomBar(
                canConfirm = picked != null,
                onConfirm = { picked?.let(onConfirm) },
                onMyLocation = myLocation?.let { here -> { picked = here } },
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
    }
}

private fun pickerScene(
    base: MapScene,
    picked: LatLon?,
    radiusMeters: Long?,
): MapScene {
    if (picked == null) return base
    val circle =
        radiusMeters?.let { listOf(MapShape("picker-area", listOf(GameSetup.circle(picked, it)), Ink)) }.orEmpty()
    return MapScene(base.shapes + circle, base.points + MapPoint(picked, Ink, null, PointStyle.Marker))
}

@Composable
private fun PickerTopBar(
    title: String,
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
        IconButton(onClick = onClose) { Icon(WayfareIcons.Close, contentDescription = "Close") }
        Text(title, style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
private fun PickerBottomBar(
    canConfirm: Boolean,
    onConfirm: () -> Unit,
    onMyLocation: (() -> Unit)?,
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
            if (canConfirm) "Tap the map to move the point." else "Tap the map to choose a point.",
            style = MaterialTheme.typography.bodySmall,
            color = Color.White.copy(alpha = 0.7f),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (onMyLocation != null) {
                SecondaryButton("My location", onClick = onMyLocation, icon = WayfareIcons.Locate, modifier = Modifier.weight(1f))
            }
            PrimaryButton("Use this point", onClick = onConfirm, enabled = canConfirm, modifier = Modifier.weight(1f))
        }
    }
}
