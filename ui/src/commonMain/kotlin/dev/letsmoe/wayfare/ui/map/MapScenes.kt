package dev.letsmoe.wayfare.ui.map

import androidx.compose.ui.graphics.Color
import dev.letsmoe.wayfare.session.GameSetup
import dev.letsmoe.wayfare.session.model.GameScreen
import dev.letsmoe.wayfare.session.model.LatLon
import dev.letsmoe.wayfare.session.model.Marker
import dev.letsmoe.wayfare.session.model.PlayerPosition
import dev.letsmoe.wayfare.session.model.PlayerVisibility
import dev.letsmoe.wayfare.session.model.Tone
import dev.letsmoe.wayfare.session.model.Widget
import dev.letsmoe.wayfare.session.model.Zone
import dev.letsmoe.wayfare.ui.theme.Accent
import dev.letsmoe.wayfare.ui.theme.TextMuted
import dev.letsmoe.wayfare.ui.theme.color
import dev.letsmoe.wayfare.ui.theme.teamColor

/** The colour of a point that stands for this phone. */
val MyLocationColor = Color(0xFF6CB6FF)

/** Turns a map widget, the live positions and this phone's location into a scene. */
fun mapSceneOf(
    widget: Widget.Map,
    screen: GameScreen,
    positions: List<PlayerPosition>,
    me: LatLon?,
): MapScene =
    MapScene(
        shapes = widget.zones.map { zoneShape(it, screen) },
        points =
            widget.markers.map(::markerPoint) +
                visiblePositions(widget.players, screen, positions).map { personPoint(it, screen) } +
                listOfNotNull(me?.let { MapPoint(it, MyLocationColor, "You", PointStyle.Me) }),
    )

private fun zoneShape(
    zone: Zone,
    screen: GameScreen,
): MapShape =
    when (zone) {
        is Zone.Circle -> {
            MapShape(zone.id, listOf(GameSetup.circle(zone.center, zone.radiusMeters)), toneColor(zone.tone), zone.label)
        }

        is Zone.Area -> {
            val color = if (zone.owner != null) screen.teamColor(zone.owner) else toneColor(zone.tone)
            MapShape(zone.id, zone.rings, color, zone.label)
        }
    }

/** On the map the default tone is the app accent, because plain white would vanish on tiles. */
private fun toneColor(tone: Tone): Color = if (tone == Tone.Default) Accent else tone.color()

private fun markerPoint(marker: Marker): MapPoint = MapPoint(marker.position, toneColor(marker.tone), marker.label)

private fun personPoint(
    position: PlayerPosition,
    screen: GameScreen,
): MapPoint =
    MapPoint(
        position = position.position,
        color = if (position.team != null) screen.teamColor(position.team) else TextMuted,
        label = screen.playerName(position.player),
        style = PointStyle.Person,
    )

/**
 * The live positions this widget asks for. The session already hides what the player may not see;
 * the widget can only narrow that further, to the player's own team or to nobody.
 */
internal fun visiblePositions(
    visibility: PlayerVisibility,
    screen: GameScreen,
    positions: List<PlayerPosition>,
): List<PlayerPosition> =
    when (visibility) {
        PlayerVisibility.None -> emptyList()
        PlayerVisibility.All -> positions.filter { it.player != screen.me }
        PlayerVisibility.Team -> positions.filter { it.player != screen.me && it.team == screen.myTeam }
    }
