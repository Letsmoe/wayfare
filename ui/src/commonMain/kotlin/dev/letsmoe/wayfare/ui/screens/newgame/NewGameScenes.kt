package dev.letsmoe.wayfare.ui.screens.newgame

import androidx.compose.ui.graphics.Color
import dev.letsmoe.wayfare.session.PlayArea
import dev.letsmoe.wayfare.session.Region
import dev.letsmoe.wayfare.session.Station
import dev.letsmoe.wayfare.session.model.LatLon
import dev.letsmoe.wayfare.ui.map.MapPoint
import dev.letsmoe.wayfare.ui.map.MapScene
import dev.letsmoe.wayfare.ui.map.MapShape
import dev.letsmoe.wayfare.ui.map.MyLocationColor
import dev.letsmoe.wayfare.ui.map.PointStyle
import dev.letsmoe.wayfare.ui.theme.Accent
import dev.letsmoe.wayfare.ui.theme.Ink
import dev.letsmoe.wayfare.ui.theme.TeamPalette
import dev.letsmoe.wayfare.ui.theme.TextPrimary

/**
 * The preview of a play area: its outline, the stations found in it (unless there are too many to
 * read, see [StationMarkers]) and the districts or regions, the latter in different colours so
 * neighbours can be told apart.
 */
fun playAreaScene(
    area: PlayArea?,
    stations: List<Station> = emptyList(),
    regions: List<Region> = emptyList(),
    showAreaOutline: Boolean = true,
    me: LatLon? = null,
): MapScene {
    val mePoint = listOfNotNull(me?.let { MapPoint(it, MyLocationColor, "You", PointStyle.Me) })
    if (area == null) return MapScene(points = mePoint)
    val outline = if (showAreaOutline) listOf(MapShape("area", area.rings, Accent)) else emptyList()
    val shown = if (StationMarkers.shouldShow(stations.size)) stations else emptyList()
    val markers = shown.map { MapPoint(it.position, TextPrimary, null, PointStyle.Marker) }
    return MapScene(
        shapes = outline + regions.mapIndexed { index, region -> regionShape(region, TeamPalette.colorAt(index)) },
        points = markers + mePoint,
    )
}

/**
 * The outline being drawn: the filled shape once it has three corners, and every corner as a dot.
 * With fewer corners there is nothing to fill, and a polygon of two points is not valid GeoJSON.
 */
fun outlineScene(
    outline: Outline,
    me: LatLon? = null,
): MapScene {
    val shape = outline.area?.let { listOf(MapShape("outline", it.rings, Accent)) }.orEmpty()
    val corners = outline.corners.map { MapPoint(it, Ink, null, PointStyle.Marker) }
    return MapScene(
        shapes = shape,
        points = corners + listOfNotNull(me?.let { MapPoint(it, MyLocationColor, "You", PointStyle.Me) }),
    )
}

private fun regionShape(
    region: Region,
    color: Color,
): MapShape = MapShape(region.id, region.rings, color, region.name)
