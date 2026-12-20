package dev.letsmoe.wayfare.ui.screens.newgame

import dev.letsmoe.wayfare.session.PlayArea
import dev.letsmoe.wayfare.session.PresetZones
import dev.letsmoe.wayfare.session.Region
import dev.letsmoe.wayfare.session.model.LatLon
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot

/** Where to put things in a set of race zones. */
object RaceZones {
    /**
     * A point that lies in [zone]: the middle of its bounds, or if that is outside it (a zone that
     * wraps around another, or has several parts) the middle of its biggest ring's corners, or
     * failing that its first corner.
     */
    fun centre(zone: Region): LatLon {
        val area = PlayArea(zone.rings)
        val boundsMiddle = area.center
        if (boundsMiddle in area) return boundsMiddle
        val biggest = zone.rings.maxBy { ring -> PlayArea(listOf(ring)).spanMeters }
        val middle = LatLon(biggest.sumOf { it.latE6 } / biggest.size, biggest.sumOf { it.lonE6 } / biggest.size)
        return if (middle in area) middle else biggest.first()
    }

    /**
     * The zone to finish in before the player picks one: the one farthest from [from] (the start),
     * so the race crosses the map. Null if there are no zones.
     */
    fun defaultFinishZone(
        zones: List<Region>,
        from: LatLon?,
    ): String? {
        if (zones.isEmpty()) return null
        val origin = from ?: PlayArea(zones.flatMap { it.rings }).center
        val scale = cos(origin.latitude * PI / 180)
        return zones
            .maxBy { zone ->
                val centre = centre(zone)
                val dLat = (centre.latE6 - origin.latE6).toDouble()
                val dLon = (centre.lonE6 - origin.lonE6) * scale
                hypot(dLat, dLon)
            }.id
    }
}

/**
 * What a race would be with the current form: the zones, and the finish zone, finish and start
 * with their defaults filled in. Made once per change by [NewGameState.raceSetup]; making the zones
 * of a preset joins the outlines of hundreds of suburbs.
 */
data class RaceSetup(
    val zones: PresetZones,
    val finishZone: String?,
    val finish: RacePoint?,
    val start: RacePoint?,
) {
    /** Whether the game can be created: two zones to unlock, and somewhere to finish. */
    val isReady: Boolean get() = zones.zones.size >= 2 && finishZone != null && finish != null

    /** Whether the finish point is outside the finish zone, which is allowed but likely a slip. */
    val finishOutsideZone: Boolean
        get() {
            val zone = zones.zones.firstOrNull { it.id == finishZone } ?: return false
            val point = finish?.position ?: return false
            return point !in PlayArea(zone.rings)
        }

    companion object {
        fun of(
            settings: RaceSettings,
            regions: List<Region>,
            here: LatLon?,
        ): RaceSetup {
            val zones = settings.zonesFrom(regions)
            val start =
                when (val choice = settings.start) {
                    RaceStart.Here -> here?.let { RacePoint(it, "Start") }
                    RaceStart.None -> null
                    is RaceStart.At -> choice.point
                }
            val finishZone =
                settings.finishZone?.takeIf { id -> zones.zones.any { it.id == id } }
                    ?: RaceZones.defaultFinishZone(zones.zones, start?.position)
            val finish =
                settings.finish ?: zones.zones
                    .firstOrNull { it.id == finishZone }
                    ?.let { RacePoint(RaceZones.centre(it), "Finish") }
            return RaceSetup(zones, finishZone, finish, start)
        }
    }
}
