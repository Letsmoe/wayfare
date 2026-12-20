package dev.letsmoe.wayfare.ui.map

import androidx.compose.ui.graphics.Color
import dev.letsmoe.wayfare.session.model.GameScreen
import dev.letsmoe.wayfare.session.model.PlayerPosition
import dev.letsmoe.wayfare.session.model.PlayerVisibility
import dev.letsmoe.wayfare.session.model.Widget
import dev.letsmoe.wayfare.ui.preview.PreviewCenter
import dev.letsmoe.wayfare.ui.preview.PreviewScreens
import dev.letsmoe.wayfare.ui.theme.TeamPalette
import dev.letsmoe.wayfare.ui.theme.teamColor
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MapSceneTest {
    private val screen: GameScreen = PreviewScreens.seeking()
    private val map = screen.widgets.filterIsInstance<Widget.Map>().single()

    private fun position(
        player: String,
        team: String?,
    ) = PlayerPosition(player, team, PreviewCenter, 10, 0)

    @Test
    fun anEmptySceneHasNoBounds() {
        assertNull(MapScene().bounds())
    }

    @Test
    fun boundsCoverShapesAndPoints() {
        val bounds = assertNotNull(mapSceneOf(map, screen, emptyList(), null).bounds())
        assertTrue(bounds.south < bounds.north && bounds.west < bounds.east)
        assertTrue(bounds.south <= PreviewCenter.latitude && bounds.north >= PreviewCenter.latitude)
    }

    @Test
    fun aSinglePointGrowsToAWorthwhileBox() {
        val scene = MapScene(points = listOf(MapPoint(PreviewCenter, Color.White)))
        val box = assertNotNull(scene.bounds()).atLeastCityBlock()
        assertTrue(box.north - box.south >= 0.004 - 1e-9)
        assertTrue(box.east - box.west >= 0.004 - 1e-9)
    }

    @Test
    fun circlesBecomePolygonsInTheirToneColour() {
        val scene = mapSceneOf(map, screen, emptyList(), null)
        val circle = scene.shapes.first { it.id == "zone" }
        assertEquals(48, circle.rings.single().size)
    }

    @Test
    fun ownedAreasTakeTheirTeamsColour() {
        val finished = PreviewScreens.finished()
        val widget = finished.widgets.filterIsInstance<Widget.Map>().single()
        val shapes = mapSceneOf(widget, finished, emptyList(), null).shapes
        assertEquals(finished.teamColor("team-1"), shapes.first { it.id == "a" }.color)
        assertEquals(finished.teamColor("team-2"), shapes.first { it.id == "b" }.color)
        assertEquals(TeamPalette.colorAt(1), finished.teamColor("team-2"), "a team without a colour takes its palette slot")
    }

    @Test
    fun widgetsNarrowWhichPlayersAreShown() {
        val positions = listOf(position("p-ben", "team-1"), position("p-caro", "team-2"), position("p-ana", "team-1"))
        assertEquals(emptyList(), visiblePositions(PlayerVisibility.None, screen, positions))
        assertEquals(listOf("p-ben"), visiblePositions(PlayerVisibility.Team, screen, positions).map { it.player })
        assertEquals(listOf("p-ben", "p-caro"), visiblePositions(PlayerVisibility.All, screen, positions).map { it.player })
    }

    @Test
    fun myOwnLocationIsDrawnAsMe() {
        val scene = mapSceneOf(map, screen, emptyList(), PreviewCenter)
        assertEquals(1, scene.points.count { it.style == PointStyle.Me })
    }
}
