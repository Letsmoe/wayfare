package dev.letsmoe.wayfare.ui.screens.newgame

import dev.letsmoe.wayfare.session.StationKind

/** The hiding zone radii, in meters; a big game on a country needs zones of several kilometres. */
val ZoneRadiusMeters = StepScale(listOf(200, 300, 400, 500, 750, 1_000, 1_500, 2_000, 3_000, 4_000, 5_000))

data class HideAndSeekSettings(
    val area: PlayAreaDraft = PlayAreaDraft(),
    /** What the player chose; null follows [StationKind.suggestedFor] the area as it changes. */
    val chosenKinds: Set<StationKind>? = null,
    val includeDistricts: Boolean = false,
    /** The district level the player chose; null takes [RegionLevels.default]. */
    val districtLevel: Int? = null,
    val hidingMinutes: Int = 30,
    val zoneRadiusMeters: Int = 500,
) {
    /** The station kinds that count as hiding spots. */
    val stationKinds: Set<StationKind>
        get() = chosenKinds ?: area.area?.let(StationKind::suggestedFor).orEmpty()

    companion object {
        val HidingMinutes: IntRange = 10..90
    }
}

data class ClaimTheMapSettings(
    val area: PlayAreaDraft = PlayAreaDraft(),
    /** The region level the player chose; null takes [RegionLevels.default]. */
    val regionLevel: Int? = null,
    val durationMinutes: Int = 240,
) {
    companion object {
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
