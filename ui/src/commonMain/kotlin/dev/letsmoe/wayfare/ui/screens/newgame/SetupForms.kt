package dev.letsmoe.wayfare.ui.screens.newgame

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.letsmoe.wayfare.session.Region
import dev.letsmoe.wayfare.session.RegionLevel
import dev.letsmoe.wayfare.session.model.LatLon
import dev.letsmoe.wayfare.ui.components.ChoiceChip
import dev.letsmoe.wayfare.ui.components.SettingsSliderRow
import dev.letsmoe.wayfare.ui.components.SettingsStepSliderRow
import dev.letsmoe.wayfare.ui.components.SettingsSwitchRow
import dev.letsmoe.wayfare.ui.components.SurfaceCard
import dev.letsmoe.wayfare.ui.format.formatDistance
import dev.letsmoe.wayfare.ui.format.formatMinutes
import dev.letsmoe.wayfare.ui.theme.Warning
import dev.letsmoe.wayfare.ui.theme.WayfareTheme

/** The setup form of hide and seek: play area, station kinds, optional districts, timings. */
@Composable
fun HideAndSeekForm(
    state: NewGameState,
    myLocation: LatLon?,
    viewModel: NewGameViewModel,
) {
    val settings = state.hideAndSeek
    val scene =
        playAreaScene(
            state.area,
            stations = state.stations.valueOrNull.orEmpty(),
            regions = if (settings.includeDistricts) state.regions.valueOrNull.orEmpty() else emptyList(),
            me = myLocation,
        )
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        PlayAreaEditor(
            draft = settings.area,
            scene = scene,
            myLocation = myLocation,
            places = state.places,
            placesAround = state.placesAround,
            onDraftChange = { draft -> viewModel.updateHideAndSeek { it.copy(area = draft) } },
            onLookUpPlaces = viewModel::lookUpPlaces,
            onRetry = viewModel::retry,
        )
        if (state.area != null) {
            StationsCard(state, viewModel)
        }
        DistrictsCard(state, viewModel)
        SurfaceCard {
            SettingsSliderRow(
                title = "Time to hide",
                value = settings.hidingMinutes,
                valueRange = HideAndSeekSettings.HidingMinutes,
                valueLabel = formatMinutes(settings.hidingMinutes.toLong()),
                onValueChange = { minutes -> viewModel.updateHideAndSeek { it.copy(hidingMinutes = minutes) } },
            )
            SettingsStepSliderRow(
                title = "Hiding zone radius",
                index = ZoneRadiusMeters.indexOfNearest(settings.zoneRadiusMeters),
                stepCount = ZoneRadiusMeters.values.size,
                valueLabel = formatDistance(settings.zoneRadiusMeters.toLong()),
                onIndexChange = { index -> viewModel.updateHideAndSeek { it.copy(zoneRadiusMeters = ZoneRadiusMeters.valueAt(index)) } },
            )
        }
    }
}

/** Whether hide and seek uses districts, and which level of them. */
@Composable
private fun DistrictsCard(
    state: NewGameState,
    viewModel: NewGameViewModel,
) {
    val settings = state.hideAndSeek
    SurfaceCard(contentPadding = 4) {
        SettingsSwitchRow(
            title = "Use districts",
            description = "Seekers may ask whether the hiders are in the same district.",
            isChecked = settings.includeDistricts,
            onCheckedChange = { on -> viewModel.updateHideAndSeek { it.copy(includeDistricts = on) } },
        )
        if (settings.includeDistricts && state.area != null) {
            Column(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 8.dp)) {
                RegionPicker(
                    levels = state.regionLevels,
                    regions = state.regions,
                    selected = state.regionLevel,
                    onSelect = { level -> viewModel.updateHideAndSeek { it.copy(districtLevel = level) } },
                    onRetry = viewModel::retry,
                    loadingText = "Looking for districts...",
                    emptyText = "No districts are mapped here.",
                ) { districts -> MutedText("${districts.size} districts found") }
            }
        }
    }
}

/** Which kinds of station count as hiding spots, and how many were found. */
@Composable
private fun StationsCard(
    state: NewGameState,
    viewModel: NewGameViewModel,
) {
    val kinds = state.hideAndSeek.stationKinds
    SurfaceCard {
        Text("Stations", style = MaterialTheme.typography.titleMedium)
        Text(
            "The hiders hide at one of these. Big areas start with rail only, as there would be too many stops.",
            style = MaterialTheme.typography.bodyMedium,
            color = WayfareTheme.colors.textMuted,
            modifier = Modifier.padding(top = 4.dp, bottom = 12.dp),
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            StationKinds.all.forEach { kind ->
                ChoiceChip(
                    text = StationKinds.label(kind),
                    selected = kind in kinds,
                    onClick = {
                        viewModel.updateHideAndSeek { it.copy(chosenKinds = StationKinds.toggled(it.stationKinds, kind)) }
                    },
                )
            }
        }
        if (kinds.isEmpty()) {
            MutedText("Choose at least one kind of station.", Modifier.padding(top = 12.dp))
        } else {
            LoadStatus(state.stations, "Looking for stations...", viewModel::retry) { stations ->
                MutedText(stationSummary(stations.size), Modifier.padding(top = 12.dp))
            }
        }
    }
}

/** The line under the station chips. */
internal fun stationSummary(count: Int): String =
    when {
        count == 0 -> "No stations here. Try a bigger area or more kinds of station."
        count == 1 -> "1 station found"
        else -> "$count stations found"
    }

/** The setup form of claim the map: play area, size of the regions, duration. */
@Composable
fun ClaimTheMapForm(
    state: NewGameState,
    myLocation: LatLon?,
    viewModel: NewGameViewModel,
) {
    val settings = state.claimTheMap
    val scene = playAreaScene(state.area, regions = settings.claimable(state.regions.valueOrNull.orEmpty()), me = myLocation)
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        PlayAreaEditor(
            draft = settings.area,
            scene = scene,
            myLocation = myLocation,
            places = state.places,
            placesAround = state.placesAround,
            onDraftChange = { draft -> viewModel.updateClaimTheMap { it.copy(area = draft) } },
            onLookUpPlaces = viewModel::lookUpPlaces,
            onRetry = viewModel::retry,
        )
        if (state.area != null) {
            SurfaceCard {
                Text("Regions to claim", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Teams claim these one by one. Pick how big a region is.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = WayfareTheme.colors.textMuted,
                    modifier = Modifier.padding(top = 4.dp),
                )
                RegionPicker(
                    levels = state.regionLevels,
                    regions = state.regions,
                    selected = state.regionLevel,
                    onSelect = { level -> viewModel.updateClaimTheMap { it.copy(regionLevel = level) } },
                    onRetry = viewModel::retry,
                    loadingText = "Looking for regions...",
                    emptyText = "No regions are mapped here. Try a bigger area.",
                ) { regions ->
                    val claimable = settings.claimable(regions)
                    MutedText(
                        if (regions.isEmpty()) "No regions found. Try a bigger area or size." else "${claimable.size} regions to claim",
                    )
                    RegionCounts.warning(claimable.size)?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = Warning) }
                    if (regions.size > ZoneGroupSettings.Count.first) {
                        ZoneGroupingControls(regions, settings.grouping) { change ->
                            viewModel.updateClaimTheMap { it.copy(grouping = change(it.grouping)) }
                        }
                    }
                }
            }
        }
        SurfaceCard {
            SettingsSliderRow(
                title = "Game length",
                value = settings.durationMinutes,
                valueRange = ClaimTheMapSettings.Duration,
                valueLabel = formatMinutes(settings.durationMinutes.toLong()),
                onValueChange = { minutes -> viewModel.updateClaimTheMap { it.copy(durationMinutes = minutes) } },
            )
        }
    }
}

/**
 * The level of regions to use as chips, and what was found at that level. [levels] and [regions]
 * are fetched one after the other, each with its own spinner and retry; [summary] says what the
 * loaded regions are.
 */
@Composable
internal fun RegionPicker(
    levels: Load<List<RegionLevel>>,
    regions: Load<List<Region>>,
    selected: Int?,
    onSelect: (Int) -> Unit,
    onRetry: () -> Unit,
    loadingText: String,
    emptyText: String,
    summary: @Composable (List<Region>) -> Unit,
) {
    LoadStatus(levels, loadingText, onRetry) { available ->
        if (available.isEmpty()) {
            MutedText(emptyText, Modifier.padding(top = 12.dp))
        } else {
            Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    available.forEach { level ->
                        ChoiceChip(level.label, selected = level.level == selected, onClick = { onSelect(level.level) }, exclusive = true)
                    }
                }
                LoadStatus(regions, loadingText, onRetry) { summary(it) }
            }
        }
    }
}

@Composable
internal fun MutedText(
    text: String,
    modifier: Modifier = Modifier,
) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = WayfareTheme.colors.textMuted, modifier = modifier)
}

/** The setup form of bingo: board size and duration. */
@Composable
fun BingoForm(
    state: NewGameState,
    viewModel: NewGameViewModel,
) {
    SurfaceCard {
        SettingsSliderRow(
            title = "Board size",
            value = state.bingo.size,
            valueRange = BingoSettings.Size,
            valueLabel = "${state.bingo.size} x ${state.bingo.size}",
            onValueChange = { size -> viewModel.updateBingo { it.copy(size = size) } },
        )
        SettingsSliderRow(
            title = "Game length",
            value = state.bingo.durationMinutes,
            valueRange = BingoSettings.Duration,
            valueLabel = formatMinutes(state.bingo.durationMinutes.toLong()),
            onValueChange = { minutes -> viewModel.updateBingo { it.copy(durationMinutes = minutes) } },
        )
    }
}
