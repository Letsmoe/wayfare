package dev.letsmoe.wayfare.session

import dev.letsmoe.wayfare.session.geodata.CatalogGeoData
import dev.letsmoe.wayfare.session.model.LatLon
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.respondError
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CatalogGeoDataTest {
    private val base = "https://example.org/geodata"
    private val requests = mutableListOf<String>()

    /** Two stations inside the test area (one tram stop), one outside it. */
    private val stations =
        """{"format":2,"stations":[
            ["n1","Alexanderplatz",52521566,13411280,6],
            ["n2","Hackescher Markt",52522605,13402360,8],
            ["n3","Potsdam Hbf",52391780,13066730,1]]}"""

    /** Mitte as a box around Alexanderplatz; Spandau far west. Rings are delta-encoded. */
    private val districts =
        """{"format":2,"level":9,"regions":[
            ["r1","Mitte",[52500000,13350000,52550000,13430000],[[52500000,13350000,50000,0,0,80000,-50000,0]]],
            ["r2","Spandau",[52500000,13150000,52580000,13250000],[[52500000,13150000,80000,0,0,100000,-80000,0]]]]}"""

    private val index =
        """{"format":2,"countries":[{"code":"de","name":"Germany","bbox":[47270000,5860000,55060000,15050000],"layers":[
            {"layer":"stations","file":"de-stations.json.gz","url":"$base/de-stations.json.gz"},
            {"layer":"regions","level":9,"label":"City districts","file":"de-regions-9.json.gz","url":"$base/de-regions-9.json.gz"},
            {"layer":"regions","level":10,"label":"Localities","tiles":[
              {"file":"de-regions-10-0.json.gz","bbox":[52500000,13350000,52550000,13430000],"url":"$base/de-regions-10-0.json.gz"},
              {"file":"de-regions-10-1.json.gz","bbox":[48000000,11000000,48300000,11800000],"url":"$base/de-regions-10-1.json.gz"}]}]}]}"""

    private val catalog =
        CatalogGeoData(
            http =
                HttpClient(
                    MockEngine { request ->
                        val url = request.url.toString()
                        requests += url
                        when {
                            url.endsWith("index.json") -> respond(index)
                            url.endsWith("de-stations.json.gz") -> respond(gzip(stations))
                            url.endsWith("de-regions-9.json.gz") -> respond(gzip(districts))
                            url.endsWith("de-regions-10-0.json.gz") -> respond(gzip(districts.replace("\"level\":9", "\"level\":10")))
                            else -> respondError(HttpStatusCode.NotFound)
                        }
                    },
                ),
            fallback = NoData,
            indexUrl = "$base/index.json",
        )

    private val centralBerlin = PlayArea.circle(LatLon(52_520_000, 13_405_000), 5_000)

    @Test
    fun `stations come from the country file, inside the area and of the wanted kinds`() =
        runTest {
            val all = catalog.stations(centralBerlin, StationKind.entries.toSet())
            assertEquals(listOf("Alexanderplatz", "Hackescher Markt"), all.map { it.name })
            assertEquals(setOf(StationKind.Subway, StationKind.LightRail), all.first().kinds)
            val railOnly = catalog.stations(centralBerlin, setOf(StationKind.Rail))
            assertEquals(emptyList(), railOnly)
        }

    @Test
    fun `regions are the ones overlapping the area, and only their level's file is downloaded`() =
        runTest {
            assertEquals(RegionLevel(9, "City districts"), catalog.regionLevels(centralBerlin).first())
            val regions = catalog.regions(centralBerlin, 9)
            assertEquals(listOf("Mitte"), regions.map { it.name })
            assertEquals(
                4,
                regions
                    .single()
                    .rings
                    .single()
                    .size,
            )
            assertEquals(listOf("$base/index.json", "$base/de-regions-9.json.gz"), requests)
        }

    @Test
    fun `of a tiled level only the tiles overlapping the area are downloaded`() =
        runTest {
            assertEquals(listOf("Mitte"), catalog.regions(centralBerlin, 10).map { it.name })
            assertEquals(listOf("$base/index.json", "$base/de-regions-10-0.json.gz"), requests)
        }

    @Test
    fun `a point lies in the regions around it`() =
        runTest {
            val places = catalog.placesAt(LatLon(52_521_566, 13_411_280))
            assertEquals(listOf("Mitte", "Mitte"), places.map { it.region.name })
            assertEquals(listOf(9, 10), places.map { it.level.level })
        }

    @Test
    fun `a region becomes a play area without detail far below its size`() {
        // A 10 km square whose edges wobble by about 2 m: the wobble goes, the corners stay.
        val wobbly =
            (0..400).map { i ->
                val step = i % 100
                val wobble = if (i % 2 == 0) 0L else 20L
                when (i / 100) {
                    0 -> LatLon(52_500_000 + wobble, 13_300_000L + step * 1_400)
                    1 -> LatLon(52_500_000L + step * 900, 13_440_000 + wobble)
                    2 -> LatLon(52_590_000 + wobble, 13_440_000L - step * 1_400)
                    else -> LatLon(52_590_000L - step * 900, 13_300_000 + wobble)
                }
            }
        val area = PlayArea.of(Region("r", "Square", listOf(wobbly)))
        val corners = area.rings.single()
        assertTrue(corners.size in 4..6, "${corners.size} points left")
    }

    @Test
    fun `places no country file covers fall back`() =
        runTest {
            val sydney = PlayArea.circle(LatLon(-33_870_000, 151_210_000), 5_000)
            assertEquals(listOf("fallback"), catalog.stations(sydney, StationKind.entries.toSet()).map { it.name })
        }

    @Test
    fun `a large area suggests only mainline stations`() {
        val germany = PlayArea.circle(LatLon(51_000_000, 10_000_000), 300_000)
        assertEquals(setOf(StationKind.Rail), StationKind.suggestedFor(germany))
        assertEquals(StationKind.entries.toSet(), StationKind.suggestedFor(centralBerlin))
    }

    private fun gzip(text: String): ByteArray =
        ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(text.encodeToByteArray()) } }.toByteArray()

    private object NoData : GeoData {
        override suspend fun stations(
            area: PlayArea,
            kinds: Set<StationKind>,
        ) = listOf(Station("x", "fallback", LatLon(0, 0)))

        override suspend fun regionLevels(area: PlayArea) = emptyList<RegionLevel>()

        override suspend fun regions(
            area: PlayArea,
            level: Int,
        ) = emptyList<Region>()
    }
}
