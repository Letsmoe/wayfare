package dev.letsmoe.wayfare.session

import dev.letsmoe.wayfare.engine.Value
import dev.letsmoe.wayfare.engine.long
import dev.letsmoe.wayfare.engine.table
import dev.letsmoe.wayfare.engine.text
import dev.letsmoe.wayfare.session.model.LatLon
import kotlin.math.cos
import kotlin.math.roundToLong
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GameSetupRaceTest {
    /** A square of [side] microdegrees whose south-west corner is at ([lat], [lon]). */
    private fun square(
        id: String,
        lat: Long,
        lon: Long,
        side: Long = 10_000,
    ) = Region(
        id,
        id.replaceFirstChar { it.uppercase() },
        listOf(listOf(LatLon(lat, lon), LatLon(lat, lon + side), LatLon(lat + side, lon + side), LatLon(lat + side, lon))),
    )

    private val north = square("north", -27_300_000, 153_000_000)
    private val south = square("south", -27_400_000, 153_000_000)
    private val finish = LatLon(-27_395_000, 153_005_000)

    private fun race(
        zones: List<Region> = listOf(north, south),
        start: LatLon? = LatLon(-27_295_000, 153_005_000),
        deck: String = "general",
    ) = GameSetup.race(
        zones = zones,
        finishZone = "south",
        finish = finish,
        finishRadiusMeters = 250,
        start = start,
        startName = "Home",
        finishName = "Pub",
        durationMinutes = 360,
        deck = deck,
    )

    @Test
    fun theParametersFollowTheGameContract() {
        val params = race()
        val zones = assertNotNull(params["zones"].table)
        assertEquals(2, zones.items.size)
        val first = assertNotNull(zones[1].table)
        assertEquals("north", first["id"].text)
        assertEquals("North", first["name"].text)
        val ring = assertNotNull(assertNotNull(first["rings"].table)[1].table)
        assertEquals(4, ring.items.size)
        assertEquals(-27_300_000L, ring[1].table?.get("lat")?.long)
        assertEquals(153_000_000L, ring[1].table?.get("lon")?.long)

        assertEquals("south", params["finish_zone"].text)
        val end = assertNotNull(params["finish"].table)
        assertEquals(finish.latE6, end["lat"].long)
        assertEquals(finish.lonE6, end["lon"].long)
        assertEquals(250L, end["radius_m"].long)
        assertEquals("Pub", end["name"].text)
        val begin = assertNotNull(params["start"].table)
        assertEquals(-27_295_000L, begin["lat"].long)
        assertEquals("Home", begin["name"].text)
        assertEquals(360 * 60_000L, params["duration_ms"].long)
        assertEquals("general", params["deck"].text)
    }

    @Test
    fun everyNumberIsAnInteger() {
        fun check(value: Value) {
            when (value) {
                is Value.Table -> (value.items + value.fields.values).forEach(::check)
                is Value.Text, is Value.Integer -> Unit
                else -> error("unexpected $value")
            }
        }
        check(race())
    }

    @Test
    fun theGeoScaleComesFromTheCentreOfTheZones() {
        val params = race()
        // The zones span -27.4 to -27.29 degrees: the centre is about -27.345.
        val expected = (cos(-27.345 * kotlin.math.PI / 180) * 65536).roundToLong()
        val scale = assertNotNull(params["geo_scale"].long)
        assertTrue(kotlin.math.abs(scale - expected) < 20, "geo_scale $scale is close to $expected")
    }

    @Test
    fun theStartIsOptionalAndNamesDefault() {
        val params = GameSetup.race(zones = listOf(north, south), finishZone = "north", finish = finish)
        assertNull(params["start"].table)
        assertEquals("Finish", params["finish"].table?.get("name")?.text)
        assertEquals(300L, params["finish"].table?.get("radius_m")?.long)
        assertEquals(7 * 60 * 60_000L, params["duration_ms"].long)
        assertEquals("general", params["deck"].text)
        val withStart = GameSetup.race(zones = listOf(north, south), finishZone = "north", finish = finish, start = finish)
        assertEquals("Start", withStart["start"].table?.get("name")?.text)
    }

    @Test
    fun detailBelowAFractionOfTheSizeIsDropped() {
        // A long straight edge with 200 almost collinear points (1 m off) across 100 km.
        val edge = (0..200).map { LatLon(-27_000_000 + it * 4_500L, 153_000_000 + (it % 2) * 10L) }
        val corner = listOf(LatLon(-26_000_000, 153_500_000), LatLon(-27_000_000, 154_000_000))
        val big = Region("big", "Big", listOf(edge + corner))
        val params = race(zones = listOf(big, south))
        val rings = assertNotNull(assertNotNull(params["zones"].table)[1].table?.get("rings")?.table)
        val kept = assertNotNull(rings[1].table).items.size
        assertTrue(kept < 20, "kept $kept of ${edge.size + corner.size} points")
    }

    @Test
    fun aZoneKeepsItsRingsEvenWhenAllOfThemAreTiny() {
        val tiny = Region("tiny", "Tiny", listOf(listOf(LatLon(0, 0), LatLon(1, 0), LatLon(0, 1))))
        val params = race(zones = listOf(tiny, south), start = null)
        assertEquals(
            3,
            params["zones"]
                .table
                ?.get(1)
                ?.table
                ?.get("rings")
                ?.table
                ?.get(1)
                ?.table
                ?.items
                ?.size,
        )
    }

    @Test
    fun badInputIsRefused() {
        assertFailsWith<IllegalArgumentException> { race(zones = listOf(south)) }
        assertFailsWith<IllegalArgumentException> { race(zones = listOf(north, north.copy(id = "x")), deck = "general") }
        assertFailsWith<IllegalArgumentException> { race(deck = "pirate") }
    }

    @Test
    fun theDecksAreTheOnesTheGameShips() {
        assertEquals(listOf("general", "brisbane"), GameSetup.raceDecks)
    }
}
