package dev.letsmoe.wayfare.ui.screens.newgame

import dev.letsmoe.wayfare.session.Place
import dev.letsmoe.wayfare.session.PlayArea
import dev.letsmoe.wayfare.session.model.LatLon

/** How the player describes the play area. */
enum class AreaMode(
    val label: String,
) {
    /** A city, district or state the player is in, from the map data. */
    Place("Place"),

    /** A centre and a radius. */
    Circle("Circle"),

    /** An outline drawn with a finger on a map. */
    Draw("Draw"),
}

/** A place chosen as the play area, with its outline simplified once (see [PlayArea.of]). */
data class ChosenPlace(
    val place: Place,
    val area: PlayArea,
) {
    val name: String get() = place.region.name

    companion object {
        fun of(place: Place): ChosenPlace = ChosenPlace(place, PlayArea.of(place.region))

        /**
         * The place to start with among [places] (coarsest first): the biggest one that is still
         * a city-sized game, such as the city rather than its state; the smallest if all are bigger.
         */
        fun default(places: List<Place>): Place? =
            places
                .lastOrNull { PlayArea(it.region.rings).spanMeters > CITY_SPAN_METERS }
                ?.let { tooBig -> places.getOrNull(places.indexOf(tooBig) + 1) ?: tooBig }
                ?: places.firstOrNull()

        private const val CITY_SPAN_METERS = 60_000L
    }
}

/** The radius steps of a circular play area, in kilometres: fine for cities, coarse for countries. */
val RadiusKm = StepScale(listOf(1, 2, 3, 5, 8, 10, 15, 20, 30, 50, 75, 100, 150, 200, 300, 500))

private const val DEFAULT_RADIUS_KM = 5
private const val METERS_PER_KM = 1_000L

/**
 * A hand-drawn play area: the line the player's finger drew around it, thinned to its corners.
 * The ring closes itself from the last point back to the first, so a loose loop is enough.
 */
data class Outline(
    val corners: List<LatLon> = emptyList(),
) {
    /** Whether the line encloses an area. */
    val isComplete: Boolean get() = corners.size >= MIN_CORNERS

    val area: PlayArea? get() = if (isComplete) PlayArea(listOf(corners)) else null

    companion object {
        const val MIN_CORNERS = 3
    }
}

/**
 * What the player has entered for the play area so far; [area] is the finished shape, or null while
 * it cannot be made yet (no place chosen, no centre, or no outline). Every mode keeps its input
 * when the player switches, so going back and forth loses nothing.
 */
data class PlayAreaDraft(
    val mode: AreaMode = AreaMode.Place,
    val place: ChosenPlace? = null,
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
                AreaMode.Place -> place?.area
                AreaMode.Circle -> center?.let { PlayArea.circle(it, radiusMeters) }
                AreaMode.Draw -> outline.area
            }

    /** The circle's centre is the phone's location until the player chooses one. */
    fun withCenterIfUnset(here: LatLon): PlayAreaDraft = if (center == null) copy(center = here) else this

    /** New [places] to choose from have arrived: start with [ChosenPlace.default] of them. */
    fun withDefaultPlace(places: List<Place>): PlayAreaDraft = copy(place = ChosenPlace.default(places)?.let(ChosenPlace::of))
}
