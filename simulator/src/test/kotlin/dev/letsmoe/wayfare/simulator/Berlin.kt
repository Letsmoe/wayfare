package dev.letsmoe.wayfare.simulator

import dev.letsmoe.wayfare.engine.GeoPoint

/** A few real places in central Berlin for game tests. */
object Berlin {
    val alexanderplatz = GeoPoint.fromDegrees(52.521918, 13.413215)
    val hackescherMarkt = GeoPoint.fromDegrees(52.522605, 13.402360)
    val friedrichstrasse = GeoPoint.fromDegrees(52.520270, 13.386900)
    val potsdamerPlatz = GeoPoint.fromDegrees(52.509648, 13.375959)
    val ostkreuz = GeoPoint.fromDegrees(52.503040, 13.469010)

    /** cos(52.5°) * 65536: the longitude scale for distances here. */
    const val GEO_SCALE = 39895L

    val stations =
        listOf(
            station("alex", "Alexanderplatz", alexanderplatz),
            station("hacke", "Hackescher Markt", hackescherMarkt),
            station("fried", "Friedrichstraße", friedrichstrasse),
            station("potsdam", "Potsdamer Platz", potsdamerPlatz),
            station("ostkreuz", "Ostkreuz", ostkreuz),
        )

    /**
     * Four rectangular districts, a little larger than [Simulation.BERLIN_CENTRE] together, so a
     * wandering bot is always inside exactly one of them. The ids are the compass corners.
     */
    val districts =
        listOf(
            district("nw", "Northwest", 52_520_000, 52_570_000, 13_320_000, 13_405_000),
            district("ne", "Northeast", 52_520_000, 52_570_000, 13_405_000, 13_490_000),
            district("sw", "Southwest", 52_470_000, 52_520_000, 13_320_000, 13_405_000),
            district("se", "Southeast", 52_470_000, 52_520_000, 13_405_000, 13_490_000),
        )

    /** A place far from every district. */
    val munich = GeoPoint.fromDegrees(48.137154, 11.576124)

    private fun district(
        id: String,
        name: String,
        minLat: Long,
        maxLat: Long,
        minLon: Long,
        maxLon: Long,
    ): Map<String, Any> {
        fun corner(
            lat: Long,
            lon: Long,
        ) = mapOf("lat" to lat, "lon" to lon)
        val ring = listOf(corner(minLat, minLon), corner(minLat, maxLon), corner(maxLat, maxLon), corner(maxLat, minLon))
        return mapOf("id" to id, "name" to name, "rings" to listOf(ring))
    }

    private fun station(
        id: String,
        name: String,
        at: GeoPoint,
    ) = mapOf("id" to id, "name" to name, "lat" to at.latE6, "lon" to at.lonE6)
}
