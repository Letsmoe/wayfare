package dev.letsmoe.wayfare.ui.screens.newgame

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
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
import dev.letsmoe.wayfare.session.PlayArea
import dev.letsmoe.wayfare.session.Region
import dev.letsmoe.wayfare.session.ZoneGroup
import dev.letsmoe.wayfare.session.ZoneGrouping
import dev.letsmoe.wayfare.ui.components.ChoiceChip
import dev.letsmoe.wayfare.ui.components.PrimaryButton
import dev.letsmoe.wayfare.ui.components.SecondaryButton
import dev.letsmoe.wayfare.ui.components.SettingsSliderRow
import dev.letsmoe.wayfare.ui.components.SettingsSwitchRow
import dev.letsmoe.wayfare.ui.components.TextInputDialog
import dev.letsmoe.wayfare.ui.components.glassSurface
import dev.letsmoe.wayfare.ui.icons.WayfareIcons
import dev.letsmoe.wayfare.ui.map.GameMap
import dev.letsmoe.wayfare.ui.map.MapPoint
import dev.letsmoe.wayfare.ui.map.MapScene
import dev.letsmoe.wayfare.ui.map.MapShape
import dev.letsmoe.wayfare.ui.map.PointStyle
import dev.letsmoe.wayfare.ui.theme.Canvas
import dev.letsmoe.wayfare.ui.theme.Ink
import dev.letsmoe.wayfare.ui.theme.TeamPalette
import dev.letsmoe.wayfare.ui.theme.TextPrimary

/**
 * A full-screen map of [regions] coloured by the zone each belongs to. Tapping a region selects
 * it; the bar at the bottom moves it to another zone or a new one, or renames its zone. Closing
 * throws the changes away; [onDone] gets the edited grouping.
 */
@Composable
fun ZoneEditorDialog(
    regions: List<Region>,
    start: List<ZoneGroup>,
    onDone: (List<ZoneGroup>) -> Unit,
    onDismiss: () -> Unit,
) {
    var groups by remember { mutableStateOf(start) }
    var selected by remember { mutableStateOf<String?>(null) }
    var renaming by remember { mutableStateOf<ZoneGroup?>(null) }
    val areas = remember(regions) { regions.map { it.id to PlayArea(it.rings) } }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Canvas)) {
            GameMap(
                scene = zoneEditorScene(regions, groups, selected),
                modifier = Modifier.fillMaxSize(),
                fitKey = Unit,
                onTap = { point -> selected = areas.firstOrNull { (_, area) -> point in area }?.first },
            )
            Row(
                Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(12.dp)
                    .fillMaxWidth()
                    .glassSurface()
                    .padding(end = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onDismiss) { Icon(WayfareIcons.Close, contentDescription = "Close without saving") }
                Text("Edit zones (${groups.size})", style = MaterialTheme.typography.titleMedium)
            }
            ZoneEditorBar(
                region = regions.firstOrNull { it.id == selected },
                groups = groups,
                onGroupsChange = { groups = it },
                onRename = { renaming = it },
                onDone = { onDone(groups) },
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
    }
    renaming?.let { zone ->
        TextInputDialog(
            title = "Rename zone",
            initial = zone.name,
            label = "Name",
            onSave = { name ->
                groups = ZoneGrouping.rename(groups, zone.id, name)
                renaming = null
            },
            onDismiss = { renaming = null },
        )
    }
}

/** What to do with the selected [region]: move it to another zone or a new one, or rename its zone. */
@Composable
private fun ZoneEditorBar(
    region: Region?,
    groups: List<ZoneGroup>,
    onGroupsChange: (List<ZoneGroup>) -> Unit,
    onRename: (ZoneGroup) -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier
            .navigationBarsPadding()
            .padding(start = 12.dp, end = 12.dp, bottom = 40.dp)
            .fillMaxWidth()
            .glassSurface()
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val zone = region?.let { groups.firstOrNull { group -> it.id in group.regionIds } }
        if (region == null || zone == null) {
            Text(
                "Tap a region to move it to another zone or rename its zone.",
                style = MaterialTheme.typography.bodySmall,
                color = Color.White.copy(alpha = 0.7f),
            )
        } else {
            Text("${region.name} is in ${zone.name}. Move it to:", style = MaterialTheme.typography.bodyMedium)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                groups.forEach { group ->
                    ChoiceChip(
                        text = group.name,
                        selected = group.id == zone.id,
                        exclusive = true,
                        onClick = { onGroupsChange(ZoneGrouping.move(groups, region.id, group.id)) },
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SecondaryButton(
                    "New zone",
                    onClick = { onGroupsChange(ZoneGrouping.split(groups, region.id, region.name)) },
                    icon = WayfareIcons.Add,
                    modifier = Modifier.weight(1f),
                )
                SecondaryButton("Rename zone", onClick = { onRename(zone) }, icon = WayfareIcons.Edit, modifier = Modifier.weight(1f))
            }
        }
        PrimaryButton("Done", onClick = onDone, icon = WayfareIcons.Check, modifier = Modifier.fillMaxWidth())
    }
}

/** Every region in its zone's colour, the selected one outlined in white, and each zone's name at its middle. */
internal fun zoneEditorScene(
    regions: List<Region>,
    groups: List<ZoneGroup>,
    selected: String?,
): MapScene {
    val zoneIndex = groups.flatMapIndexed { index, group -> group.regionIds.map { it to index } }.toMap()
    val shapes =
        regions.map { region -> MapShape(region.id, region.rings, TeamPalette.colorAt(zoneIndex[region.id] ?: 0)) } +
            regions.filter { it.id == selected }.map { MapShape("selected", it.rings, TextPrimary) }
    val labels =
        ZoneGrouping.zones(groups, regions).map { zone ->
            MapPoint(RaceZones.centre(zone), Ink, zone.name, PointStyle.Marker)
        }
    return MapScene(shapes = shapes, points = labels)
}

/**
 * Merging the regions into fewer, bigger zones: how many, and a map to move regions between zones
 * and rename them. Changing the count starts a fresh automatic grouping.
 */
@Composable
internal fun ZoneGroupingControls(
    regions: List<Region>,
    grouping: ZoneGroupSettings,
    onChange: ((ZoneGroupSettings) -> ZoneGroupSettings) -> Unit,
) {
    var editing by remember { mutableStateOf(false) }
    SettingsSwitchRow(
        title = "Group into bigger zones",
        description = "Neighbouring regions are merged, like suburbs into parts of town.",
        isChecked = grouping.enabled,
        onCheckedChange = { on -> onChange { it.copy(enabled = on) } },
    )
    if (!grouping.enabled) return
    val range = ZoneGroupSettings.Count.first..minOf(ZoneGroupSettings.Count.last, regions.size)
    SettingsSliderRow(
        title = "Zones",
        value = grouping.count.coerceIn(range),
        valueRange = range,
        valueLabel = "${grouping.count.coerceIn(range)}",
        onValueChange = { count -> onChange { it.copy(count = count, edited = null) } },
    )
    SecondaryButton(
        text = "Edit zones on the map",
        onClick = { editing = true },
        icon = WayfareIcons.Edit,
        modifier = Modifier.fillMaxWidth(),
    )
    if (editing) {
        ZoneEditorDialog(
            regions = regions,
            start = grouping.groups(regions),
            onDone = { groups ->
                onChange { it.copy(edited = groups) }
                editing = false
            },
            onDismiss = { editing = false },
        )
    }
}
