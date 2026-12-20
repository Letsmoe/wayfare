package dev.letsmoe.wayfare.ui.screens.newgame

import androidx.compose.ui.graphics.Color
import dev.letsmoe.wayfare.session.GameSetup
import dev.letsmoe.wayfare.session.Region
import dev.letsmoe.wayfare.session.Station
import dev.letsmoe.wayfare.session.model.LatLon
import dev.letsmoe.wayfare.ui.map.MapPoint
import dev.letsmoe.wayfare.ui.map.MapScene
import dev.letsmoe.wayfare.ui.map.MapShape
import dev.letsmoe.wayfare.ui.map.MyLocationColor
import dev.letsmoe.wayfare.ui.map.PointStyle
import dev.letsmoe.wayfare.ui.theme.Accent
import dev.letsmoe.wayfare.ui.theme.TeamPalette
import dev.letsmoe.wayfare.ui.theme.TextPrimary

/**
 * The preview of a play area: its outline, the stations found in it and the districts or regions,
 * the latter in different colours so neighbours can be told apart.
 */
fun playAreaScene(
    area: PlayArea,
    stations: List<Station> = emptyList(),
    regions: List<Region> = emptyList(),
    showAreaOutline: Boolean = true,
    me: LatLon? = null,
): MapScene {
    val center = area.center ?: return MapScene(points = listOfNotNull(me?.let { MapPoint(it, MyLocationColor, "You", PointStyle.Me) }))
    val outline =
        if (showAreaOutline) listOf(MapShape("area", listOf(GameSetup.circle(center, area.radiusMeters)), Accent)) else emptyList()
    return MapScene(
        shapes = outline + regions.mapIndexed { index, region -> regionShape(region, TeamPalette.colorAt(index)) },
        points =
            stations.map { MapPoint(it.position, TextPrimary, null, PointStyle.Marker) } +
                listOfNotNull(me?.let { MapPoint(it, MyLocationColor, "You", PointStyle.Me) }),
    )
}

private fun regionShape(
    region: Region,
    color: Color,
): MapShape = MapShape(region.id, region.rings, color, region.name)
