package dev.letsmoe.wayfare.ui.screens.newgame

import dev.letsmoe.wayfare.session.RegionLevel
import dev.letsmoe.wayfare.session.StationKind
import dev.letsmoe.wayfare.ui.map.PointStyle

/** How stations are named for players; the data's own names ("subway", "light rail") are too technical. */
object StationKinds {
    /** The kinds in the order the chips are shown. */
    val all: List<StationKind> = listOf(StationKind.Rail, StationKind.Subway, StationKind.LightRail, StationKind.Tram)

    fun label(kind: StationKind): String =
        when (kind) {
            StationKind.Rail -> "Rail"
            StationKind.Subway -> "U-Bahn / Metro"
            StationKind.LightRail -> "S-Bahn / Light rail"
            StationKind.Tram -> "Tram"
        }

    /** [kinds] with [kind] switched on or off. */
    fun toggled(
        kinds: Set<StationKind>,
        kind: StationKind,
    ): Set<StationKind> = if (kind in kinds) kinds - kind else kinds + kind
}

/** How stations are drawn on the preview map: as small dots once there are many, so the map stays readable. */
object StationMarkers {
    const val MAX_FULL_SIZE = 150

    fun style(count: Int): PointStyle = if (count <= MAX_FULL_SIZE) PointStyle.Marker else PointStyle.Dot
}

/** Picking among the administrative levels that exist in an area. */
object RegionLevels {
    /**
     * The level to use before the player picks one, sized to the play area so the count of
     * regions stays playable: states for a country-sized area, districts for a region, and in a
     * city the finest level whose label mentions districts (what "same district?" questions are
     * about), otherwise the finest. [levels] come coarsest first; [spanMeters] is the area's size.
     */
    fun default(
        levels: List<RegionLevel>,
        spanMeters: Long? = null,
    ): Int? {
        if (levels.isEmpty()) return null
        val span = spanMeters ?: 0
        val sized =
            when {
                span > COUNTRY_SPAN_METERS -> levels.first()
                span > REGION_SPAN_METERS -> levels[minOf(1, levels.lastIndex)]
                else -> levels.lastOrNull { "district" in it.label.lowercase() } ?: levels.last()
            }
        return sized.level
    }

    /** The player's [chosen] level if the area still has it, otherwise the [default]. */
    fun effective(
        chosen: Int?,
        levels: List<RegionLevel>,
        spanMeters: Long? = null,
    ): Int? = chosen?.takeIf { level -> levels.any { it.level == level } } ?: default(levels, spanMeters)

    private const val COUNTRY_SPAN_METERS = 500_000L
    private const val REGION_SPAN_METERS = 80_000L
}

/** What is wrong with the number of regions a claim-the-map game would have, if anything. */
object RegionCounts {
    const val MIN = 3
    const val MAX = 200

    fun warning(count: Int): String? =
        when {
            count in 1 until MIN -> "Only $count ${if (count == 1) "region" else "regions"}: choose a bigger area or smaller regions."
            count > MAX -> "$count regions is a lot to claim. Choose a smaller area or bigger regions."
            else -> null
        }
}
