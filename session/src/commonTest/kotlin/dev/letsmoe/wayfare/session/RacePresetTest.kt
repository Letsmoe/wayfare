package dev.letsmoe.wayfare.session

import dev.letsmoe.wayfare.session.model.LatLon
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class RacePresetTest {
    private fun box(
        name: String,
        lat: Long,
        lon: Long,
    ) = Region(
        "r-$name",
        name,
        listOf(
            listOf(
                LatLon(lat, lon),
                LatLon(lat, lon + 1_000),
                LatLon(lat + 1_000, lon + 1_000),
                LatLon(lat + 1_000, lon),
            ),
        ),
    )

    private val preset =
        RacePreset(
            id = "test",
            label = "Test",
            area = PlayArea.circle(LatLon(-27_000_000, 153_000_000), 5_000),
            level = 9,
            zones =
                listOf(
                    PresetZone("North Side", listOf("Aspley", "Mount Coot-tha")),
                    PresetZone("Lonely", listOf("Nowhere")),
                    PresetZone("Far", listOf("Cedar Creek")),
                ),
            start = PresetPoint("Start", LatLon(-27_000_000, 153_000_000)),
            finish = PresetPoint("Finish", LatLon(-27_000_000, 153_001_000)),
            finishZone = "Far",
            deck = "general",
            durationMinutes = 60,
        )

    @Test
    fun aZoneIsTheUnionOfItsSuburbsRings() {
        val aspley = box("Aspley", -27_000_000, 153_000_000)
        val coot = box("Mount Coot-Tha", -27_000_000, 153_001_000)
        val result = preset.zonesFrom(listOf(aspley, coot))
        val zone = result.zones.first()
        assertEquals("north-side", zone.id)
        assertEquals("North Side", zone.name)
        assertEquals(aspley.rings + coot.rings, zone.rings)
        val area = PlayArea(zone.rings)
        assertTrue(LatLon(-26_999_500, 153_000_500) in area, "inside the first suburb")
        assertTrue(LatLon(-26_999_500, 153_001_500) in area, "inside the second suburb")
        assertTrue(LatLon(-26_998_000, 153_000_500) !in area, "outside both")
    }

    @Test
    fun namesMatchWithoutCaringForCaseAndPunctuation() {
        val result = preset.zonesFrom(listOf(box("ASPLEY", 0, 0), box("Mount Coot tha", 0, 5_000)))
        assertEquals(
            2,
            result.zones
                .first()
                .rings.size,
        )
        assertTrue(result.missing.none { it.zone == "North Side" })
    }

    @Test
    fun suburbsThatAreNotInTheDataAreReportedAndEmptyZonesLeftOut() {
        val result = preset.zonesFrom(listOf(box("Aspley", 0, 0)))
        assertEquals(
            listOf(MissingSuburb("North Side", "Mount Coot-tha"), MissingSuburb("Lonely", "Nowhere"), MissingSuburb("Far", "Cedar Creek")),
            result.missing,
        )
        assertEquals(listOf("North Side"), result.zones.map { it.name })
    }

    @Test
    fun aNameFoundTwiceTakesTheOneNearestTheMiddleOfTheArea() {
        val near = box("Cedar Creek", -27_000_500, 153_000_000)
        val far = box("Cedar Creek", -27_900_000, 153_000_000)
        assertEquals(
            near.rings,
            preset
                .zonesFrom(listOf(far, near))
                .zones
                .single()
                .rings,
        )
        assertEquals(
            near.rings,
            preset
                .zonesFrom(listOf(near, far))
                .zones
                .single()
                .rings,
        )
    }

    @Test
    fun idsAreSlugsOfTheNames() {
        assertEquals("no-mans-land", PresetZone("No Man's Land", emptyList()).id)
        assertEquals("west-westside", PresetZone("West-Westside", emptyList()).id)
    }

    @Test
    fun theBrisbanePresetIsConsistent() {
        val brisbane = RacePresets.brisbane
        assertEquals(27, brisbane.zones.size)
        assertEquals(
            brisbane.zones.size,
            brisbane.zones
                .map { it.id }
                .toSet()
                .size,
            "zone ids are unique",
        )
        val suburbs = brisbane.zones.flatMap { it.suburbs }
        assertEquals(suburbs.size, suburbs.map { it.lowercase() }.toSet().size, "no suburb is in two zones")
        assertTrue(suburbs.all { it == it.trim() && it.isNotEmpty() })
        assertEquals("no-mans-land", brisbane.finishZoneId)
        assertEquals(9, brisbane.level)
        assertEquals("brisbane", brisbane.deck)
        assertTrue(brisbane.deck in GameSetup.raceDecks)
        assertEquals(7 * 60L, brisbane.durationMinutes)
        assertEquals("Shorncliffe station", brisbane.start.name)
        assertEquals("Logan Hyperdome", brisbane.finish.name)
        assertTrue(brisbane.start.position in brisbane.area)
        assertTrue(brisbane.finish.position in brisbane.area)
        assertTrue(
            brisbane.zones
                .first { it.name == "Northside" }
                .suburbs
                .contains("Shorncliffe"),
        )
        assertTrue(
            brisbane.zones
                .first { it.name == "No Man's Land" }
                .suburbs
                .contains("Shailer Park"),
        )
    }
}
