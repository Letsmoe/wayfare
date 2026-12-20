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
import dev.letsmoe.wayfare.ui.components.SegmentedChoice
import dev.letsmoe.wayfare.ui.components.SettingsStepSliderRow
import dev.letsmoe.wayfare.ui.components.SurfaceCard
import dev.letsmoe.wayfare.ui.format.formatAcross
import dev.letsmoe.wayfare.ui.icons.WayfareIcons
import dev.letsmoe.wayfare.ui.map.GameMap
import dev.letsmoe.wayfare.ui.map.MapScene
import dev.letsmoe.wayfare.ui.map.PointPickerDialog
import dev.letsmoe.wayfare.ui.theme.WayfareTheme

private val PreviewHeight = 220.dp

/**
 * Choosing where the game is played, shared by the games that have a play area: a circle (centre
 * and radius) or an outline drawn corner by corner on a full-screen map. An inline map shows the
 * result with what was found in it ([scene]) and how big it is.
 */
@Composable
fun PlayAreaEditor(
    draft: PlayAreaDraft,
    scene: MapScene,
    myLocation: LatLon?,
    onDraftChange: (PlayAreaDraft) -> Unit,
    modifier: Modifier = Modifier,
) {
    var pickingCenter by remember { mutableStateOf(false) }
    var drawing by remember { mutableStateOf(false) }
    SurfaceCard(modifier) {
        Text("Play area", style = MaterialTheme.typography.titleMedium)
        Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SegmentedChoice(
                options = AreaMode.entries.map { it.label },
                selectedIndex = draft.mode.ordinal,
                onSelect = { index ->
                    val mode = AreaMode.entries[index]
                    onDraftChange(draft.copy(mode = mode))
                    // Nothing to see in draw mode until there is an outline: go straight to drawing it.
                    if (mode == AreaMode.Draw && draft.outline.corners.isEmpty()) drawing = true
                },
            )
            AreaPreview(draft, scene)
            when (draft.mode) {
                AreaMode.Circle -> {
                    CircleControls(draft, onDraftChange, onMoveCenter = { pickingCenter = true })
                }

                AreaMode.Draw -> {
                    SecondaryButton(
                        text = if (draft.outline.isComplete) "Edit outline" else "Draw on map",
                        onClick = { drawing = true },
                        icon = WayfareIcons.Edit,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
    if (pickingCenter) {
        PointPickerDialog(
            title = "Centre of the play area",
            initial = draft.center ?: myLocation,
            previewRadiusMeters = draft.radiusMeters,
            myLocation = myLocation,
            onConfirm = {
                onDraftChange(draft.copy(center = it))
                pickingCenter = false
            },
            onDismiss = { pickingCenter = false },
        )
    }
    if (drawing) {
        OutlineDrawDialog(
            start = draft.outline,
            fallbackCenter = draft.center,
            myLocation = myLocation,
            onDone = {
                onDraftChange(draft.copy(mode = AreaMode.Draw, outline = it))
                drawing = false
            },
            onDismiss = { drawing = false },
        )
    }
}

/** The inline map of the finished area and how big it is, or a hint what to do while there is none. */
@Composable
private fun AreaPreview(
    draft: PlayAreaDraft,
    scene: MapScene,
) {
    val area = draft.area
    if (area == null) {
        Text(emptyHint(draft.mode), style = MaterialTheme.typography.bodyMedium, color = WayfareTheme.colors.textMuted)
        return
    }
    GameMap(
        scene = scene,
        modifier = Modifier.fillMaxWidth().height(PreviewHeight).clip(RoundedCornerShape(14.dp)),
        interactive = false,
        fitKey = area,
    )
    Text(formatAcross(area.spanMeters), style = MaterialTheme.typography.bodyMedium, color = WayfareTheme.colors.textMuted)
}

@Composable
private fun CircleControls(
    draft: PlayAreaDraft,
    onDraftChange: (PlayAreaDraft) -> Unit,
    onMoveCenter: () -> Unit,
) {
    SecondaryButton(
        text = if (draft.center == null) "Choose centre on map" else "Move centre",
        onClick = onMoveCenter,
        icon = WayfareIcons.Pin,
        modifier = Modifier.fillMaxWidth(),
    )
    SettingsStepSliderRow(
        title = "Radius",
        index = draft.radiusIndex,
        stepCount = RadiusKm.values.size,
        valueLabel = "${draft.radiusKm} km",
        onIndexChange = { onDraftChange(draft.copy(radiusIndex = it)) },
    )
}

private fun emptyHint(mode: AreaMode): String =
    when (mode) {
        AreaMode.Circle -> "Your location is not known yet. Choose the centre of the play area on the map."
        AreaMode.Draw -> "Draw the outline of the play area on the map: tap its corners one after another."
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
