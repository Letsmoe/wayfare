package dev.letsmoe.wayfare.ui.screens.newgame

import dev.letsmoe.wayfare.session.model.LatLon

/** How big a play area can be chosen, in kilometres. */
val RadiusRangeKm: IntRange = 1..30

/** Where a game is played: a centre and a radius. The centre is null until it is known. */
data class PlayArea(
    val center: LatLon? = null,
    val radiusKm: Int = 5,
) {
    val radiusMeters: Long get() = radiusKm * METERS_PER_KM
}

private const val METERS_PER_KM = 1_000L

data class HideAndSeekSettings(
    val area: PlayArea = PlayArea(),
    val includeDistricts: Boolean = false,
    val hidingMinutes: Int = 30,
    val zoneRadiusMeters: Int = 500,
) {
    companion object {
        val HidingMinutes: IntRange = 10..90
        val ZoneRadius: IntRange = 200..1_500
    }
}

data class ClaimTheMapSettings(
    val area: PlayArea = PlayArea(),
    /** OSM administrative level: 9 for large districts, 10 for small neighbourhoods. */
    val adminLevel: Int = 9,
    val durationMinutes: Int = 240,
) {
    companion object {
        val AdminLevels: List<Int> = listOf(9, 10)
        val Duration: IntRange = 30..480
    }
}

data class BingoSettings(
    val size: Int = 5,
    val durationMinutes: Int = 180,
) {
    companion object {
        val Size: IntRange = 3..5
        val Duration: IntRange = 30..480
    }
}

/** The state of something that is fetched over the network. */
sealed interface Load<out T> {
    data object Idle : Load<Nothing>

    data object Loading : Load<Nothing>

    data class Loaded<T>(
        val value: T,
    ) : Load<T>

    data class Failed(
        val message: String,
    ) : Load<Nothing>
}

/** The loaded value, or null while idle, loading or failed. */
val <T> Load<T>.valueOrNull: T? get() = (this as? Load.Loaded<T>)?.value
