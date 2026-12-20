package dev.letsmoe.wayfare.ui.screens.newgame

import dev.letsmoe.wayfare.session.PresetZones
import dev.letsmoe.wayfare.session.RacePreset
import dev.letsmoe.wayfare.session.Region
import dev.letsmoe.wayfare.session.StationKind
import dev.letsmoe.wayfare.session.ZoneGroup
import dev.letsmoe.wayfare.session.ZoneGrouping
import dev.letsmoe.wayfare.session.model.LatLon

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
    /** Whether and how the regions are merged into bigger ones to claim. */
    val grouping: ZoneGroupSettings = ZoneGroupSettings(),
) {
    /** What is claimed: the regions, or the groups of them the player asked for. */
    fun claimable(regions: List<Region>): List<Region> =
        if (grouping.enabled) ZoneGrouping.zones(grouping.groups(regions), regions) else regions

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

/** A place a race starts or finishes at, with the name the teams see for it. */
data class RacePoint(
    val position: LatLon,
    val name: String,
)

/** Where a race starts. */
sealed interface RaceStart {
    /** At the phone's location when the screen opened. */
    data object Here : RaceStart

    /** Nowhere in particular: no marker. */
    data object None : RaceStart

    data class At(
        val point: RacePoint,
    ) : RaceStart
}

/** A set of challenges Race ships with; [id] is what the game's `deck` parameter says. */
enum class RaceDeck(
    val id: String,
    val label: String,
) {
    General("general", "General"),
    Brisbane("brisbane", "Brisbane"),
    ;

    companion object {
        fun of(id: String): RaceDeck = entries.firstOrNull { it.id == id } ?: General
    }
}

/** The finish radii, in meters: a station, a square, a whole shopping centre. */
val FinishRadiusMeters = StepScale(listOf(100, 150, 200, 300, 500, 750, 1_000))

/**
 * Merging fine regions (suburbs) into zones: on, into about [count] zones, with the player's
 * [edited] grouping if they moved regions or renamed zones. Edits made for other regions (the area
 * or level changed since) are dropped for a fresh automatic grouping.
 */
data class ZoneGroupSettings(
    val enabled: Boolean = false,
    val count: Int = DEFAULT_COUNT,
    val edited: List<ZoneGroup>? = null,
) {
    fun groups(regions: List<Region>): List<ZoneGroup> =
        edited?.takeIf { ZoneGrouping.fits(it, regions) } ?: AutomaticGroups.of(regions, count)

    companion object {
        const val DEFAULT_COUNT = 20
        val Count: IntRange = 2..60
    }
}

/** The last automatic grouping, as the form asks for it on every change and grouping hundreds of suburbs takes a moment. */
private object AutomaticGroups {
    private var key: Pair<List<Region>, Int>? = null
    private var groups: List<ZoneGroup> = emptyList()

    fun of(
        regions: List<Region>,
        count: Int,
    ): List<ZoneGroup> {
        val wanted = regions to count
        if (key?.first !== regions || key?.second != count) {
            groups = ZoneGrouping.automatic(regions, count)
            key = wanted
        }
        return groups
    }
}

data class RaceSettings(
    /** Where the zones come from when there is no [preset]; the preset has an area of its own. */
    val area: PlayAreaDraft = PlayAreaDraft(),
    /** The region level the player chose; null takes [RegionLevels.default]. */
    val regionLevel: Int? = null,
    /** A race to play again, whose zones are groups of its regions; null makes every region of the level a zone. */
    val preset: RacePreset? = null,
    /** The id of the zone the finish challenge is in; null (or one that no longer exists) takes [RaceZones.defaultFinishZone]. */
    val finishZone: String? = null,
    /** The finish; null is the middle of the finish zone. */
    val finish: RacePoint? = null,
    val start: RaceStart = RaceStart.Here,
    val finishRadiusMeters: Int = 300,
    val durationMinutes: Int = 420,
    val deck: RaceDeck = RaceDeck.General,
    /** Whether and how the regions of the level are merged into bigger zones. */
    val grouping: ZoneGroupSettings = ZoneGroupSettings(),
) {
    /**
     * The zones: the one place they are made. A preset groups the regions it names; without one
     * the regions are grouped if the player asked for it, and otherwise every region is a zone.
     */
    fun zonesFrom(regions: List<Region>): PresetZones =
        preset?.zonesFrom(regions)
            ?: PresetZones(if (grouping.enabled) ZoneGrouping.zones(grouping.groups(regions), regions) else regions, emptyList())

    /** [preset] with everything it sets: its start, finish, deck and length. The area and level are the preset's. */
    fun withPreset(preset: RacePreset): RaceSettings =
        copy(
            preset = preset,
            finishZone = preset.finishZoneId,
            finish = RacePoint(preset.finish.position, preset.finish.name),
            start = RaceStart.At(RacePoint(preset.start.position, preset.start.name)),
            deck = RaceDeck.of(preset.deck),
            durationMinutes = preset.durationMinutes.toInt(),
        )

    /** Back to one zone per region: the preset's zones, start and finish do not carry over. */
    fun withoutPreset(): RaceSettings =
        copy(preset = null, finishZone = null, finish = null, start = RaceStart.Here, deck = RaceDeck.General)

    companion object {
        val Duration: IntRange = 60..720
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
