package dev.letsmoe.wayfare.ui.screens.newgame

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import dev.letsmoe.wayfare.session.model.LatLon
import dev.letsmoe.wayfare.ui.components.ErrorBlock
import dev.letsmoe.wayfare.ui.components.LoadingBlock
import dev.letsmoe.wayfare.ui.components.SecondaryButton
import dev.letsmoe.wayfare.ui.components.SettingsSliderRow
import dev.letsmoe.wayfare.ui.components.SurfaceCard
import dev.letsmoe.wayfare.ui.icons.WayfareIcons
import dev.letsmoe.wayfare.ui.map.GameMap
import dev.letsmoe.wayfare.ui.map.MapScene
import dev.letsmoe.wayfare.ui.map.PointPickerDialog
import dev.letsmoe.wayfare.ui.theme.WayfareTheme

private val PreviewHeight = 220.dp

/**
 * Choosing where the game is played: a map preview of the area and what was found in it, a button
 * to set the centre on a bigger map, and the radius.
 *
 * @param status shows what is going on with the data fetched for the area (see [LoadStatus]).
 */
@Composable
fun PlayAreaEditor(
    area: PlayArea,
    scene: MapScene,
    myLocation: LatLon?,
    onAreaChange: (PlayArea) -> Unit,
    modifier: Modifier = Modifier,
    status: @Composable () -> Unit,
) {
    var picking by remember { mutableStateOf(false) }
    SurfaceCard(modifier) {
        Text("Play area", style = MaterialTheme.typography.titleMedium)
        Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (area.center == null) {
                Text(
                    "Your location is not known yet. Choose the centre of the play area on the map.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = WayfareTheme.colors.textMuted,
                )
            } else {
                GameMap(
                    scene = scene,
                    modifier = Modifier.fillMaxWidth().height(PreviewHeight).clip(RoundedCornerShape(14.dp)),
                    interactive = false,
                    fitKey = area,
                )
            }
            SecondaryButton(
                text = if (area.center == null) "Choose centre on map" else "Move centre",
                onClick = { picking = true },
                icon = WayfareIcons.Pin,
                modifier = Modifier.fillMaxWidth(),
            )
            SettingsSliderRow(
                title = "Radius",
                value = area.radiusKm,
                valueRange = RadiusRangeKm,
                valueLabel = "${area.radiusKm} km",
                onValueChange = { onAreaChange(area.copy(radiusKm = it)) },
            )
            status()
        }
    }
    if (picking) {
        PointPickerDialog(
            title = "Centre of the play area",
            initial = area.center ?: myLocation,
            previewRadiusMeters = area.radiusMeters,
            myLocation = myLocation,
            onConfirm = {
                onAreaChange(area.copy(center = it))
                picking = false
            },
            onDismiss = { picking = false },
        )
    }
}

/**
 * One line (or block) about fetched data: a spinner while loading, an error with a retry button,
 * or [loaded] with the result, such as "142 stations found".
 */
@Composable
fun <T> LoadStatus(
    load: Load<T>,
    loadingText: String,
    onRetry: () -> Unit,
    loaded: @Composable (T) -> Unit,
) {
    when (load) {
        Load.Idle -> Unit
        Load.Loading -> LoadingBlock(loadingText)
        is Load.Failed -> ErrorBlock(load.message, onRetry)
        is Load.Loaded -> loaded(load.value)
    }
}
