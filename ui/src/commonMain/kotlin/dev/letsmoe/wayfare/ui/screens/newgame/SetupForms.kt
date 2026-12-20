package dev.letsmoe.wayfare.ui.screens.newgame

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.letsmoe.wayfare.session.model.LatLon
import dev.letsmoe.wayfare.ui.components.SegmentedChoice
import dev.letsmoe.wayfare.ui.components.SettingsSliderRow
import dev.letsmoe.wayfare.ui.components.SettingsSwitchRow
import dev.letsmoe.wayfare.ui.components.SurfaceCard
import dev.letsmoe.wayfare.ui.format.formatDistance
import dev.letsmoe.wayfare.ui.format.formatMinutes
import dev.letsmoe.wayfare.ui.theme.WayfareTheme

/** The setup form of hide and seek: play area with stations, optional districts, timings. */
@Composable
fun HideAndSeekForm(
    state: NewGameState,
    myLocation: LatLon?,
    viewModel: NewGameViewModel,
) {
    val settings = state.hideAndSeek
    val scene = playAreaScene(settings.area, stations = state.stations.valueOrNull.orEmpty(), me = myLocation)
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        PlayAreaEditor(
            area = settings.area,
            scene = scene,
            myLocation = myLocation,
            onAreaChange = { area -> viewModel.updateHideAndSeek { it.copy(area = area) } },
        ) {
            LoadStatus(state.stations, "Looking for stations...", viewModel::retry) { stations ->
                val text =
                    if (stations.isEmpty()) {
                        "No stations here. Try a bigger radius or another centre."
                    } else {
                        "${stations.size} stations found"
                    }
                Text(text, style = MaterialTheme.typography.bodyMedium, color = WayfareTheme.colors.textMuted)
            }
        }
        SurfaceCard(contentPadding = 4) {
            SettingsSwitchRow(
                title = "Use districts",
                description = "Seekers may ask whether the hiders are in the same district.",
                isChecked = settings.includeDistricts,
                onCheckedChange = { on -> viewModel.updateHideAndSeek { it.copy(includeDistricts = on) } },
            )
            if (settings.includeDistricts) {
                LoadStatus(state.districts, "Looking for districts...", viewModel::retry) { districts ->
                    Text(
                        "${districts.size} districts found",
                        style = MaterialTheme.typography.bodyMedium,
                        color = WayfareTheme.colors.textMuted,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }
        }
        SurfaceCard {
            SettingsSliderRow(
                title = "Time to hide",
                value = settings.hidingMinutes,
                valueRange = HideAndSeekSettings.HidingMinutes,
                valueLabel = formatMinutes(settings.hidingMinutes.toLong()),
                onValueChange = { minutes -> viewModel.updateHideAndSeek { it.copy(hidingMinutes = minutes) } },
            )
            SettingsSliderRow(
                title = "Hiding zone radius",
                value = settings.zoneRadiusMeters,
                valueRange = HideAndSeekSettings.ZoneRadius,
                valueLabel = formatDistance(settings.zoneRadiusMeters.toLong()),
                onValueChange = { meters -> viewModel.updateHideAndSeek { it.copy(zoneRadiusMeters = meters) } },
            )
        }
    }
}

/** The setup form of claim the map: play area with regions, region size, duration. */
@Composable
fun ClaimTheMapForm(
    state: NewGameState,
    myLocation: LatLon?,
    viewModel: NewGameViewModel,
) {
    val settings = state.claimTheMap
    val scene = playAreaScene(settings.area, regions = state.regions.valueOrNull.orEmpty(), me = myLocation)
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        PlayAreaEditor(
            area = settings.area,
            scene = scene,
            myLocation = myLocation,
            onAreaChange = { area -> viewModel.updateClaimTheMap { it.copy(area = area) } },
        ) {
            LoadStatus(state.regions, "Looking for regions...", viewModel::retry) { regions ->
                val text =
                    if (regions.isEmpty()) {
                        "No regions found. Try a bigger radius or the other size."
                    } else {
                        "${regions.size} regions to claim"
                    }
                Text(text, style = MaterialTheme.typography.bodyMedium, color = WayfareTheme.colors.textMuted)
            }
        }
        SurfaceCard {
            Text("Size of a region", style = MaterialTheme.typography.titleMedium)
            SegmentedChoice(
                options = listOf("Districts", "Neighbourhoods"),
                selectedIndex = ClaimTheMapSettings.AdminLevels.indexOf(settings.adminLevel),
                onSelect = { index ->
                    viewModel.updateClaimTheMap { it.copy(adminLevel = ClaimTheMapSettings.AdminLevels[index]) }
                },
                modifier = Modifier.padding(vertical = 12.dp),
            )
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
