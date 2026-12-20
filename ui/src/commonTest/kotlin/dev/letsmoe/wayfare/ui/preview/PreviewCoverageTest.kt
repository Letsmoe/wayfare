package dev.letsmoe.wayfare.ui.preview

import dev.letsmoe.wayfare.session.ActionResult
import dev.letsmoe.wayfare.session.model.Phase
import dev.letsmoe.wayfare.ui.components.photoThumbnail
import dev.letsmoe.wayfare.ui.screens.game.GameViewModel
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PreviewCoverageTest {
    @Test
    fun theCannedScreensUseEveryWidgetType() {
        val widgets = PreviewScreens.all.flatMap { it.widgets }
        val used = widgets.map { it::class.simpleName }.toSet()
        val expected =
            setOf("Header", "Text", "Timer", "Map", "Actions", "Hand", "Card", "Questions", "Claims", "Scoreboard", "Bingo")
        assertEquals(expected, used)
    }

    @Test
    fun theCannedScreensCoverEveryPhaseThatIsShown() {
        val phases = PreviewScreens.all.map { it.phase }.toSet()
        assertTrue(phases.containsAll(listOf(Phase.Lobby, Phase.Running, Phase.Finished)))
    }

    @Test
    fun theCannedPhotoDecodesFromTheEventBody() {
        val thumb = photoThumbnail(PreviewPhoto.eventBody)
        assertTrue(thumb != null && thumb.isNotEmpty())
        assertNull(photoThumbnail(null))
    }

    @Test
    fun refusalsBecomeMessages() {
        assertNull(GameViewModel.messageOf(ActionResult.Done))
        assertEquals("not yet", GameViewModel.messageOf(ActionResult.Refused("not yet")))
        assertEquals("no location", GameViewModel.messageOf(ActionResult.Unavailable("no location")))
    }
}
