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
import dev.letsmoe.wayfare.session.MissingSuburb
import dev.letsmoe.wayfare.session.RacePresets
import dev.letsmoe.wayfare.session.Region
import dev.letsmoe.wayfare.session.model.LatLon
import dev.letsmoe.wayfare.ui.components.ChoiceChip
import dev.letsmoe.wayfare.ui.components.SecondaryButton
import dev.letsmoe.wayfare.ui.components.SegmentedChoice
import dev.letsmoe.wayfare.ui.components.SettingsSliderRow
import dev.letsmoe.wayfare.ui.components.SettingsStepSliderRow
import dev.letsmoe.wayfare.ui.components.SettingsSwitchRow
import dev.letsmoe.wayfare.ui.components.SurfaceCard
import dev.letsmoe.wayfare.ui.format.formatDistance
import dev.letsmoe.wayfare.ui.format.formatMinutes
import dev.letsmoe.wayfare.ui.icons.WayfareIcons
import dev.letsmoe.wayfare.ui.map.GameMap
import dev.letsmoe.wayfare.ui.map.MapScene
import dev.letsmoe.wayfare.ui.map.PointPickerDialog
import dev.letsmoe.wayfare.ui.theme.Warning
import dev.letsmoe.wayfare.ui.theme.WayfareTheme

private val PreviewHeight = 220.dp

/** What is wrong with the number of zones a race would have, if anything. */
object RaceZoneCounts {
    const val MIN = 2
    const val MAX = 60

    fun warning(count: Int): String? =
        when {
            count < MIN -> "A race needs at least $MIN zones: choose a bigger area or smaller regions."
            count > MAX -> "$count zones is a lot to unlock in one race. Choose a smaller area or bigger regions."
            else -> null
        }
}

/** The suburbs a preset names that the map does not have, one line per zone: "Northside: Brighton, Sandgate". */
fun missingSuburbLines(missing: List<MissingSuburb>): List<String> =
    missing.groupBy { it.zone }.map { (zone, suburbs) -> "$zone: ${suburbs.joinToString { it.name }}" }

private enum class RaceDialog { Start, Finish }

/** The setup form of Race: where the zones come from, the finish zone and point, the start, length and challenges. */
@Composable
fun RaceForm(
    state: NewGameState,
    myLocation: LatLon?,
    viewModel: NewGameViewModel,
) {
    val settings = state.race
    val setup = remember(state.race, state.regions, state.here) { state.raceSetup }
    val zones = setup.zones.zones
    val marks = RaceMarks(setup.finishZone, setup.start, setup.finish, settings.finishRadiusMeters, myLocation)
    val scene = raceScene(zones, marks, area = state.area.takeIf { settings.preset == null })
    var dialog by remember { mutableStateOf<RaceDialog?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        RaceZoneSource(state, setup, scene, myLocation, viewModel)
        if (zones.isNotEmpty()) {
            RaceFinishCard(settings, setup, zones, viewModel, onMoveFinish = { dialog = RaceDialog.Finish })
        }
        RaceStartCard(settings, setup, viewModel, onChooseStart = { dialog = RaceDialog.Start })
        RaceOptionsCard(settings, viewModel)
    }
    dialog?.let { open ->
        val base = raceScene(zones, RaceMarks(finishZone = setup.finishZone))
        val isStart = open == RaceDialog.Start
        PointPickerDialog(
            title = if (isStart) "Start point" else "Finish point",
            initial = (if (isStart) setup.start else setup.finish)?.position ?: myLocation,
            base = base,
            myLocation = myLocation,
            onConfirm = { point ->
                viewModel.updateRace {
                    if (isStart) it.copy(start = RaceStart.At(RacePoint(point, "Start"))) else it.copy(finish = RacePoint(point, "Finish"))
                }
                dialog = null
            },
            onDismiss = { dialog = null },
        )
    }
}

/**
 * Where the zones come from: a preset, or the regions of a play area and level. This is the only
 * place that decides, with [RaceSettings.zonesFrom].
 */
@Composable
private fun RaceZoneSource(
    state: NewGameState,
    setup: RaceSetup,
    scene: MapScene,
    myLocation: LatLon?,
    viewModel: NewGameViewModel,
) {
    val settings = state.race
    val presets = RacePresets.all
    SurfaceCard {
        Text("Zones", style = MaterialTheme.typography.titleMedium)
        Text(
            "Teams unlock zones by doing challenges in them. Make zones from the map, or play a race again.",
            style = MaterialTheme.typography.bodyMedium,
            color = WayfareTheme.colors.textMuted,
            modifier = Modifier.padding(top = 4.dp, bottom = 12.dp),
        )
        SegmentedChoice(
            options = listOf("From the map") + presets.map { it.label },
            selectedIndex = presets.indexOfFirst { it.id == settings.preset?.id } + 1,
            onSelect = { index ->
                val preset = presets.getOrNull(index - 1)
                if (preset?.id != settings.preset?.id) {
                    viewModel.updateRace { if (preset == null) it.withoutPreset() else it.withPreset(preset) }
                }
            },
        )
        settings.preset?.let { PresetSummary(state, setup, scene, viewModel) }
    }
    if (settings.preset == null) {
        PlayAreaEditor(
            draft = settings.area,
            scene = scene,
            myLocation = myLocation,
            places = state.places,
            placesAround = state.placesAround,
            onDraftChange = { draft -> viewModel.updateRace { it.copy(area = draft) } },
            onLookUpPlaces = viewModel::lookUpPlaces,
            onRetry = viewModel::retry,
        )
        if (state.area != null) RegionLevelCard(state, viewModel)
    }
}

/** The size of the regions that become zones, whether to group them, and how many zones there are. */
@Composable
private fun RegionLevelCard(
    state: NewGameState,
    viewModel: NewGameViewModel,
) {
    val grouping = state.race.grouping
    SurfaceCard {
        Text("Size of a zone", style = MaterialTheme.typography.titleMedium)
        Text(
            "Every region of this size becomes a zone, or a group of them if you group them below.",
            style = MaterialTheme.typography.bodyMedium,
            color = WayfareTheme.colors.textMuted,
            modifier = Modifier.padding(top = 4.dp),
        )
        RegionPicker(
            levels = state.regionLevels,
            regions = state.regions,
            selected = state.regionLevel,
            onSelect = { level -> viewModel.updateRace { it.copy(regionLevel = level) } },
            onRetry = viewModel::retry,
            loadingText = "Looking for regions...",
            emptyText = "No regions are mapped here. Try a bigger area.",
        ) { regions ->
            val zones = if (grouping.enabled) grouping.groups(regions).size else regions.size
            MutedText(
                when {
                    regions.isEmpty() -> "No regions found. Try a bigger area or size."
                    grouping.enabled -> "${regions.size} regions in $zones zones"
                    else -> "$zones zones"
                },
            )
            RaceZoneCounts.warning(zones).takeIf { regions.isNotEmpty() }?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium, color = Warning)
            }
            if (regions.size > ZoneGroupSettings.Count.first) {
                ZoneGroupingControls(regions, grouping) { change -> viewModel.updateRace { it.copy(grouping = change(it.grouping)) } }
            }
        }
    }
}

/** What a preset sets, whether the map had all its suburbs, and a map of its zones. */
@Composable
private fun PresetSummary(
    state: NewGameState,
    setup: RaceSetup,
    scene: MapScene,
    viewModel: NewGameViewModel,
) {
    val preset = state.race.preset ?: return
    Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        MutedText("Each zone is a group of suburbs. Teams start at ${preset.start.name} and finish at ${preset.finish.name}.")
        LoadStatus(state.regions, "Looking for suburbs...", viewModel::retry) {
            MutedText("${setup.zones.zones.size} zones found")
            if (setup.zones.missing.isNotEmpty()) MissingSuburbs(setup.zones.missing)
            if (setup.zones.zones.isNotEmpty()) {
                GameMap(
                    scene = scene,
                    modifier = Modifier.fillMaxWidth().height(PreviewHeight).clip(RoundedCornerShape(14.dp)),
                    interactive = false,
                    fitKey = preset.area,
                )
            }
        }
        SecondaryButton(
            "Use zones from the map",
            onClick = { viewModel.updateRace { it.withoutPreset() } },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun MissingSuburbs(missing: List<MissingSuburb>) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            "The map does not have ${missing.size} of these suburbs. They are left out of their zones:",
            style = MaterialTheme.typography.bodyMedium,
            color = Warning,
        )
        missingSuburbLines(missing).forEach { line ->
            Text(line, style = MaterialTheme.typography.bodySmall, color = WayfareTheme.colors.textMuted)
        }
    }
}

/** The finish zone, the finish point and how close a team must get. */
@Composable
private fun RaceFinishCard(
    settings: RaceSettings,
    setup: RaceSetup,
    zones: List<Region>,
    viewModel: NewGameViewModel,
    onMoveFinish: () -> Unit,
) {
    SurfaceCard {
        Text("Finish", style = MaterialTheme.typography.titleMedium)
        Text(
            "A team must do a challenge in the finish zone, then reach the finish point to win.",
            style = MaterialTheme.typography.bodyMedium,
            color = WayfareTheme.colors.textMuted,
            modifier = Modifier.padding(top = 4.dp, bottom = 12.dp),
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            zones.forEach { zone ->
                ChoiceChip(
                    text = zone.name,
                    selected = zone.id == setup.finishZone,
                    onClick = { viewModel.updateRace { it.copy(finishZone = zone.id, finish = null) } },
                    exclusive = true,
                )
            }
        }
        Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            setup.finish?.let { MutedText("Finish point: ${it.name}") }
            if (setup.finishOutsideZone) {
                Text("The finish point is outside the finish zone.", style = MaterialTheme.typography.bodyMedium, color = Warning)
            }
            SecondaryButton("Choose finish point", onClick = onMoveFinish, icon = WayfareIcons.Flag, modifier = Modifier.fillMaxWidth())
        }
        SettingsStepSliderRow(
            title = "Finish radius",
            index = FinishRadiusMeters.indexOfNearest(settings.finishRadiusMeters),
            stepCount = FinishRadiusMeters.values.size,
            valueLabel = formatDistance(settings.finishRadiusMeters.toLong()),
            onIndexChange = { index -> viewModel.updateRace { it.copy(finishRadiusMeters = FinishRadiusMeters.valueAt(index)) } },
        )
    }
}

/** Where the teams start: here, a point on the map, or nowhere in particular. */
@Composable
private fun RaceStartCard(
    settings: RaceSettings,
    setup: RaceSetup,
    viewModel: NewGameViewModel,
    onChooseStart: () -> Unit,
) {
    val choice = settings.start
    SurfaceCard {
        Text("Start", style = MaterialTheme.typography.titleMedium)
        Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SegmentedChoice(
                options = listOf("My location", "On the map", "No start"),
                selectedIndex =
                    when (choice) {
                        RaceStart.Here -> 0
                        is RaceStart.At -> 1
                        RaceStart.None -> 2
                    },
                onSelect = { index ->
                    when (index) {
                        0 -> viewModel.updateRace { it.copy(start = RaceStart.Here) }
                        1 -> onChooseStart()
                        else -> viewModel.updateRace { it.copy(start = RaceStart.None) }
                    }
                },
            )
            MutedText(
                when {
                    setup.start != null -> "Start point: ${setup.start.name}"
                    choice == RaceStart.Here -> "Your location is not known yet, so there is no start marker."
                    else -> "No start marker. Teams start wherever they are, and begin in the zone they are in."
                },
            )
        }
    }
}

/** Game length and challenge deck. */
@Composable
private fun RaceOptionsCard(
    settings: RaceSettings,
    viewModel: NewGameViewModel,
) {
    SurfaceCard {
        SettingsSliderRow(
            title = "Game length",
            value = settings.durationMinutes,
            valueRange = RaceSettings.Duration,
            valueLabel = formatMinutes(settings.durationMinutes.toLong()),
            onValueChange = { minutes -> viewModel.updateRace { it.copy(durationMinutes = minutes) } },
        )
        Text("Challenges", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 12.dp))
        Text(
            "The general deck works anywhere. The Brisbane deck is the one from the Brisbane rules sheet.",
            style = MaterialTheme.typography.bodyMedium,
            color = WayfareTheme.colors.textMuted,
            modifier = Modifier.padding(top = 4.dp, bottom = 12.dp),
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            RaceDeck.entries.forEach { deck ->
                ChoiceChip(
                    deck.label,
                    selected = deck == settings.deck,
                    onClick = { viewModel.updateRace { it.copy(deck = deck) } },
                    exclusive = true,
                )
            }
        }
    }
}
