package dev.letsmoe.wayfare.session

import dev.letsmoe.wayfare.session.model.LatLon
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.measureTime

class ZoneGroupingTest {
    /** A side x side grid of 1 km squares near Brisbane, named "r<row>-<column>". */
    private fun grid(side: Int): List<Region> =
        (0 until side).flatMap { row ->
            (0 until side).map { column ->
                val south = -27_500_000L + row * 9_000L
                val west = 153_000_000L + column * 10_000L
                val ring =
                    listOf(
                        LatLon(south, west),
                        LatLon(south, west + 10_000),
                        LatLon(south + 9_000, west + 10_000),
                        LatLon(south + 9_000, west),
                    )
                Region("r$row-$column", "R$row-$column", listOf(ring))
            }
        }

    @Test
    fun aGridIsGroupedIntoTheWantedNumberOfSimilarZones() {
        val regions = grid(10)
        val groups = ZoneGrouping.automatic(regions, 10)
        assertEquals(10, groups.size)
        assertTrue(ZoneGrouping.fits(groups, regions), "every region in exactly one zone")
        val sizes = groups.map { it.regionIds.size }
        assertTrue(sizes.all { it in 5..20 }, "zone sizes were $sizes")
    }

    @Test
    fun zonesAreMadeOfNeighbours() {
        val regions = grid(8)
        val groups = ZoneGrouping.automatic(regions, 8)
        for (group in groups) {
            val cells = group.regionIds.map { id -> id.removePrefix("r").split("-").map(String::toInt) }
            // Each zone is connected: every cell can be reached from the first by side-sharing steps.
            val reached = mutableSetOf(cells.first())
            var grew = true
            while (grew) {
                grew = false
                for (cell in cells) {
                    if (cell !in reached && reached.any { (r, c) -> kotlin.math.abs(r - cell[0]) + kotlin.math.abs(c - cell[1]) == 1 }) {
                        reached += cell
                        grew = true
                    }
                }
            }
            assertEquals(cells.size, reached.size, "zone ${group.name} is split: ${group.regionIds}")
        }
    }

    @Test
    fun aZoneIsTheUnionOfItsRegions() {
        val regions = grid(3)
        val groups = ZoneGrouping.automatic(regions, 2)
        val zones = ZoneGrouping.zones(groups, regions)
        assertEquals(2, zones.size)
        assertEquals(9, zones.sumOf { it.rings.size })
        val zone = zones.first()
        val member = regions.first { it.id == groups.first().regionIds.first() }
        assertTrue(PlayArea(member.rings).center in PlayArea(zone.rings))
    }

    @Test
    fun regionsMoveBetweenZonesAndEmptyZonesDisappear() {
        val groups = listOf(ZoneGroup("g1", "North", listOf("a", "b")), ZoneGroup("g2", "South", listOf("c")))
        val moved = ZoneGrouping.move(groups, "c", "g1")
        assertEquals(listOf(ZoneGroup("g1", "North", listOf("a", "b", "c"))), moved)
        val split = ZoneGrouping.split(groups, "a", "Alpha")
        assertEquals(listOf("b"), split.first { it.id == "g1" }.regionIds)
        assertEquals(ZoneGroup("g3", "Alpha", listOf("a")), split.last())
        assertEquals("Top", ZoneGrouping.rename(groups, "g1", "Top").first().name)
    }

    @Test
    fun aGroupingOnlyFitsTheRegionsItWasMadeFor() {
        val regions = grid(3)
        val groups = ZoneGrouping.automatic(regions, 3)
        assertTrue(ZoneGrouping.fits(groups, regions))
        assertFalse(ZoneGrouping.fits(groups, regions.drop(1)))
    }

    @Test
    fun aCityOfSuburbsIsGroupedQuickly() {
        val regions = grid(32)
        val time = measureTime { ZoneGrouping.automatic(regions, 25) }
        assertTrue(time.inWholeMilliseconds < 3_000, "grouping 1024 regions took $time")
    }
}
