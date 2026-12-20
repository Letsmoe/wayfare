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

    private fun station(
        id: String,
        name: String,
        at: GeoPoint,
    ) = mapOf("id" to id, "name" to name, "lat" to at.latE6, "lon" to at.lonE6)
}
