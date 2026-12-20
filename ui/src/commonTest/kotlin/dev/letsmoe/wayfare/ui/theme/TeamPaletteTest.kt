package dev.letsmoe.wayfare.ui.theme

import androidx.compose.ui.graphics.Color
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class TeamPaletteTest {
    @Test
    fun hexColoursParseWithOrWithoutHash() {
        assertEquals(Color(0xFF56B4E9), TeamPalette.parseHex("#56B4E9"))
        assertEquals(Color(0xFF56B4E9), TeamPalette.parseHex(" 56b4e9 "))
    }

    @Test
    fun invalidColoursFallBackToThePalette() {
        assertNull(TeamPalette.parseHex("red"))
        assertNull(TeamPalette.parseHex("#12345"))
        assertEquals(TeamPalette.colorAt(2), TeamPalette.resolve("nonsense", 2))
        assertEquals(TeamPalette.colorAt(0), TeamPalette.resolve(null, 6), "the palette wraps around")
    }

    @Test
    fun theSixPaletteColoursAreDistinct() {
        assertEquals(6, TeamPalette.hex.toSet().size)
    }
}
