package dev.letsmoe.wayfare.ui.screens.newgame

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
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
import dev.letsmoe.wayfare.session.Place
import dev.letsmoe.wayfare.session.model.LatLon
import dev.letsmoe.wayfare.ui.components.ChoiceChip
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
 * Choosing where the game is played, shared by the games that have a play area: a place the
 * player is in (from [places], looked up around [placesAround]), a circle (centre and radius), or
 * an outline drawn with a finger on a full-screen map. An inline map shows the result with what
 * was found in it ([scene]) and how big it is.
 */
@Composable
fun PlayAreaEditor(
    draft: PlayAreaDraft,
    scene: MapScene,
    myLocation: LatLon?,
    places: Load<List<Place>>,
    placesAround: LatLon?,
    onDraftChange: (PlayAreaDraft) -> Unit,
    onLookUpPlaces: (LatLon) -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var dialog by remember { mutableStateOf<AreaDialog?>(null) }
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
                    if (mode == AreaMode.Draw && !draft.outline.isComplete) dialog = AreaDialog.Outline
                },
            )
            AreaPreview(draft, scene)
            when (draft.mode) {
                AreaMode.Place -> {
                    PlaceControls(draft, places, onDraftChange, onElsewhere = { dialog = AreaDialog.Places }, onRetry = onRetry)
                }

                AreaMode.Circle -> {
                    CircleControls(draft, onDraftChange, onMoveCenter = { dialog = AreaDialog.Center })
                }

                AreaMode.Draw -> {
                    SecondaryButton(
                        text = if (draft.outline.isComplete) "Draw again" else "Draw on map",
                        onClick = { dialog = AreaDialog.Outline },
                        icon = WayfareIcons.Edit,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
    dialog?.let { open ->
        AreaDialogs(open, draft, myLocation, placesAround, onDraftChange, onLookUpPlaces, onClose = { dialog = null })
    }
}

/** The full-screen maps the play area editor opens. */
private enum class AreaDialog { Center, Places, Outline }

@Composable
private fun AreaDialogs(
    dialog: AreaDialog,
    draft: PlayAreaDraft,
    myLocation: LatLon?,
    placesAround: LatLon?,
    onDraftChange: (PlayAreaDraft) -> Unit,
    onLookUpPlaces: (LatLon) -> Unit,
    onClose: () -> Unit,
) {
    when (dialog) {
        AreaDialog.Center -> {
            PointPickerDialog(
                title = "Centre of the play area",
                initial = draft.center ?: myLocation,
                previewRadiusMeters = draft.radiusMeters,
                myLocation = myLocation,
                onConfirm = {
                    onDraftChange(draft.copy(center = it))
                    onClose()
                },
                onDismiss = onClose,
            )
        }

        AreaDialog.Places -> {
            PointPickerDialog(
                title = "Where to play",
                initial = placesAround ?: myLocation,
                myLocation = myLocation,
                onConfirm = {
                    onLookUpPlaces(it)
                    onClose()
                },
                onDismiss = onClose,
            )
        }

        AreaDialog.Outline -> {
            OutlineDrawDialog(
                start = draft.outline,
                fallbackCenter = draft.center,
                myLocation = myLocation,
                onDone = {
                    onDraftChange(draft.copy(mode = AreaMode.Draw, outline = it))
                    onClose()
                },
                onDismiss = onClose,
            )
        }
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
        emptyHint(draft.mode)?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = WayfareTheme.colors.textMuted) }
        return
    }
    GameMap(
        scene = scene,
        modifier = Modifier.fillMaxWidth().height(PreviewHeight).clip(RoundedCornerShape(14.dp)),
        interactive = false,
        fitKey = area,
    )
    val what = if (draft.mode == AreaMode.Place) draft.place?.let { "${it.name}, " }.orEmpty() else ""
    Text(what + formatAcross(area.spanMeters), style = MaterialTheme.typography.bodyMedium, color = WayfareTheme.colors.textMuted)
}

/**
 * The places the player is in as chips, coarsest first (state, district, city...), and a way to
 * look somewhere else. Each chip says which level it is, as names repeat across levels.
 */
@Composable
private fun PlaceControls(
    draft: PlayAreaDraft,
    places: Load<List<Place>>,
    onDraftChange: (PlayAreaDraft) -> Unit,
    onElsewhere: () -> Unit,
    onRetry: () -> Unit,
) {
    LoadStatus(places, "Finding the places around you...", onRetry) { found ->
        if (found.isEmpty()) {
            Text(
                "No mapped places here. Choose another spot, or use a circle or draw the area.",
                style = MaterialTheme.typography.bodyMedium,
                color = WayfareTheme.colors.textMuted,
            )
        } else {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                found.forEach { place ->
                    ChoiceChip(
                        text = placeLabel(place),
                        // By id: comparing the outlines point by point on every frame is wasted work.
                        selected =
                            draft.place
                                ?.place
                                ?.region
                                ?.id == place.region.id,
                        onClick = { onDraftChange(draft.copy(place = ChosenPlace.of(place))) },
                        exclusive = true,
                    )
                }
            }
        }
    }
    SecondaryButton(
        text = "Somewhere else",
        onClick = onElsewhere,
        icon = WayfareIcons.Pin,
        modifier = Modifier.fillMaxWidth(),
    )
}

/** "Kreuzberg (City districts)": the name and the level, so "Berlin" the state and "Berlin" the city differ. */
internal fun placeLabel(place: Place): String = "${place.region.name} (${place.level.label})"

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

private fun emptyHint(mode: AreaMode): String? =
    when (mode) {
        // The place chips below say what is going on.
        AreaMode.Place -> null

        AreaMode.Circle -> "Your location is not known yet. Choose the centre of the play area on the map."

        AreaMode.Draw -> "Draw the outline of the play area on the map with your finger."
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
