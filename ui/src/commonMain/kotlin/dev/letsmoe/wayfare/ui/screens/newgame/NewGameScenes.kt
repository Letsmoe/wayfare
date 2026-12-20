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
import dev.letsmoe.wayfare.ui.theme.Success
import dev.letsmoe.wayfare.ui.theme.TeamPalette
import dev.letsmoe.wayfare.ui.theme.TextPrimary
import dev.letsmoe.wayfare.ui.theme.Warning

/**
 * The preview of a play area: its outline, the stations found in it (as dots when there are many,
 * see [StationMarkers]) and the districts or regions, the latter in different colours so neighbours
 * can be told apart.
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
    val style = StationMarkers.style(stations.size)
    val markers = stations.map { MapPoint(it.position, TextPrimary, null, style) }
    return MapScene(
        shapes = outline + regions.mapIndexed { index, region -> regionShape(region, TeamPalette.colorAt(index)) },
        points = markers + mePoint,
    )
}

/** What [raceScene] shows besides the zones. */
data class RaceMarks(
    val finishZone: String? = null,
    val start: RacePoint? = null,
    val finish: RacePoint? = null,
    val finishRadiusMeters: Int = 0,
    val me: LatLon? = null,
)

/**
 * The preview of a race: the zones in different colours, the finish zone in the warning colour, the
 * start and finish as markers and a circle where arriving counts.
 */
fun raceScene(
    zones: List<Region>,
    marks: RaceMarks = RaceMarks(),
    area: PlayArea? = null,
): MapScene {
    val outline = area?.let { listOf(MapShape("area", it.rings, Accent)) }.orEmpty()
    val shapes =
        zones.mapIndexed { index, zone ->
            if (zone.id == marks.finishZone) {
                MapShape(zone.id, zone.rings, Warning, "${zone.name} (finish zone)")
            } else {
                regionShape(zone, TeamPalette.colorAt(index))
            }
        }
    val radius =
        marks.finish
            ?.takeIf { marks.finishRadiusMeters > 0 }
            ?.let { listOf(MapShape("finish-radius", PlayArea.circle(it.position, marks.finishRadiusMeters.toLong()).rings, TextPrimary)) }
            .orEmpty()
    val points =
        listOfNotNull(
            marks.start?.let { MapPoint(it.position, Success, "Start: ${it.name}", PointStyle.Marker) },
            marks.finish?.let { MapPoint(it.position, Warning, "Finish: ${it.name}", PointStyle.Marker) },
            marks.me?.let { MapPoint(it, MyLocationColor, "You", PointStyle.Me) },
        )
    return MapScene(shapes = outline + shapes + radius, points = points)
}

/** The outline drawn so far, filled; nothing until it encloses an area. */
fun outlineScene(
    outline: Outline,
    me: LatLon? = null,
): MapScene {
    val shape = outline.area?.let { listOf(MapShape("outline", it.rings, Accent)) }.orEmpty()
    return MapScene(shapes = shape, points = listOfNotNull(me?.let { MapPoint(it, MyLocationColor, "You", PointStyle.Me) }))
}

private fun regionShape(
    region: Region,
    color: Color,
): MapShape = MapShape(region.id, region.rings, color, region.name)
