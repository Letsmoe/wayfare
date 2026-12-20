package dev.letsmoe.wayfare.ui.screens

import dev.letsmoe.wayfare.ui.screens.join.extractInvite
import dev.letsmoe.wayfare.ui.screens.settings.BatteryGuides
import dev.letsmoe.wayfare.ui.screens.settings.DefaultRelays
import dev.letsmoe.wayfare.ui.screens.settings.RelayList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RelayListTest {
    @Test
    fun addressesGetASchemeAndLoseTrailingSlashes() {
        assertEquals("wss://relay.example.com", RelayList.normalize(" relay.example.com/ "))
        assertEquals("wss://relay.example.com", RelayList.normalize("wss://relay.example.com"))
        assertEquals("ws://localhost:7777", RelayList.normalize("ws://localhost:7777"))
    }

    @Test
    fun nonsenseIsRejected() {
        assertNull(RelayList.normalize(""))
        assertNull(RelayList.normalize("two words.com"))
        assertNull(RelayList.normalize("https://example.com"))
        assertNull(RelayList.normalize("nodots"))
    }

    @Test
    fun duplicatesAreNotAdded() {
        val relays = listOf("wss://a.example")
        assertEquals(relays, RelayList.add(relays, "a.example"))
        assertEquals(relays + "wss://b.example", RelayList.add(relays, "b.example"))
        assertEquals(relays, RelayList.add(relays, "???"))
    }

    @Test
    fun fewerThanTwoRelaysIsWarnedAbout() {
        assertTrue(RelayList.isBelowRecommended(listOf("wss://a.example")))
        assertTrue(!RelayList.isBelowRecommended(DefaultRelays))
        assertEquals(emptyList(), RelayList.remove(listOf("wss://a.example"), "wss://a.example"))
    }
}

class BatteryGuidesTest {
    @Test
    fun theGuideFollowsTheManufacturer() {
        assertEquals(BatteryGuides.Xiaomi, BatteryGuides.forManufacturer("Xiaomi"))
        assertEquals(BatteryGuides.Xiaomi, BatteryGuides.forManufacturer("POCO"))
        assertEquals(BatteryGuides.ColorOs, BatteryGuides.forManufacturer("realme"))
        assertEquals(BatteryGuides.ColorOs, BatteryGuides.forManufacturer("OPPO"))
        assertEquals(BatteryGuides.Samsung, BatteryGuides.forManufacturer("samsung"))
        assertEquals(BatteryGuides.Other, BatteryGuides.forManufacturer("Google"))
    }

    @Test
    fun everyGuideHasStepsAndALink() {
        for (guide in BatteryGuides.all) {
            assertTrue(guide.steps.isNotEmpty(), guide.id)
            assertTrue(guide.link.startsWith("https://dontkillmyapp.com"), guide.id)
        }
    }
}

class InviteTextTest {
    @Test
    fun aLinkInsideAMessageWins() {
        assertEquals(
            "https://wayfare.example/join#abc",
            extractInvite("Join my game: https://wayfare.example/join#abc see you there"),
        )
        assertEquals("wayfare://join#abc", extractInvite("wayfare://join#abc."))
    }

    @Test
    fun aBareCodeStaysAsItIs() {
        assertEquals("abc123", extractInvite("  abc123 \n"))
    }
}
