package dev.letsmoe.wayfare.ui.screens.newgame

import dev.letsmoe.wayfare.session.PlayArea
import dev.letsmoe.wayfare.session.model.LatLon

/** How the player describes the play area. */
enum class AreaMode(
    val label: String,
) {
    /** A centre and a radius. */
    Circle("Circle"),

    /** Corners tapped on a map. */
    Draw("Draw"),
}

/** The radius steps of a circular play area, in kilometres: fine for cities, coarse for countries. */
val RadiusKm = StepScale(listOf(1, 2, 3, 5, 8, 10, 15, 20, 30, 50, 75, 100, 150, 200, 300, 500))

private const val DEFAULT_RADIUS_KM = 5
private const val METERS_PER_KM = 1_000L

/**
 * The corners of a hand-drawn play area, in the order they were tapped. The ring closes itself
 * from the last corner back to the first, so three corners are enough.
 */
data class Outline(
    val corners: List<LatLon> = emptyList(),
) {
    /** Whether the corners enclose an area. */
    val isComplete: Boolean get() = corners.size >= MIN_CORNERS

    val area: PlayArea? get() = if (isComplete) PlayArea(listOf(corners)) else null

    fun add(corner: LatLon): Outline = Outline(corners + corner)

    /** Removes the corner that was added last. */
    fun undo(): Outline = Outline(corners.dropLast(1))

    fun clear(): Outline = Outline()

    companion object {
        const val MIN_CORNERS = 3
    }
}

/**
 * What the player has entered for the play area so far; [area] is the finished shape, or null while
 * it cannot be made yet (no centre, or fewer than three corners). Both modes keep their input when
 * the player switches, so going back and forth loses nothing.
 */
data class PlayAreaDraft(
    val mode: AreaMode = AreaMode.Circle,
    /** The circle's centre; null until the phone's location is known or the player chooses one. */
    val center: LatLon? = null,
    val radiusIndex: Int = RadiusKm.indexOfNearest(DEFAULT_RADIUS_KM),
    val outline: Outline = Outline(),
) {
    val radiusKm: Int get() = RadiusKm.valueAt(radiusIndex)
    val radiusMeters: Long get() = radiusKm * METERS_PER_KM

    val area: PlayArea?
        get() =
            when (mode) {
                AreaMode.Circle -> center?.let { PlayArea.circle(it, radiusMeters) }
                AreaMode.Draw -> outline.area
            }

    /** The circle's centre is the phone's location until the player chooses one. */
    fun withCenterIfUnset(here: LatLon): PlayAreaDraft = if (center == null) copy(center = here) else this
}
