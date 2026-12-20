package dev.letsmoe.wayfare.ui.screens.newgame

import dev.letsmoe.wayfare.session.TeamDraft
import dev.letsmoe.wayfare.ui.theme.TeamPalette

/**
 * The team list of a new game: two teams to start with, editable names, two to six teams. Plain
 * functions on immutable lists, so the rules are easy to test.
 */
object TeamDrafts {
    const val MIN_TEAMS = 2
    const val MAX_TEAMS = 6

    /** Colour names for the palette in [TeamPalette], used for the default team names. */
    private val colorNames = listOf("Blue", "Orange", "Green", "Pink", "Yellow", "Violet")

    fun initial(): List<TeamDraft> = List(MIN_TEAMS) { draft(it) }

    fun canAdd(teams: List<TeamDraft>): Boolean = teams.size < MAX_TEAMS

    fun canRemove(teams: List<TeamDraft>): Boolean = teams.size > MIN_TEAMS

    /** Adds a team that takes the first palette colour no team has yet. */
    fun add(teams: List<TeamDraft>): List<TeamDraft> {
        if (!canAdd(teams)) return teams
        val index = (0 until MAX_TEAMS).first { slot -> teams.none { it.id == idOf(slot) } }
        return teams + draft(index)
    }

    fun remove(
        teams: List<TeamDraft>,
        id: String,
    ): List<TeamDraft> = if (canRemove(teams)) teams.filterNot { it.id == id } else teams

    fun rename(
        teams: List<TeamDraft>,
        id: String,
        name: String,
    ): List<TeamDraft> = teams.map { if (it.id == id) it.copy(name = name) else it }

    /** The teams to create: names trimmed, blank names replaced by the default for their colour. */
    fun cleaned(teams: List<TeamDraft>): List<TeamDraft> =
        teams.map { team ->
            val slot = slotOf(team.id)
            team.copy(name = team.name.trim().ifEmpty { colorNames[slot] })
        }

    /** Whether the names of [teams] are different from each other, ignoring case. */
    fun hasDistinctNames(teams: List<TeamDraft>): Boolean {
        val names = cleaned(teams).map { it.name.lowercase() }
        return names.size == names.toSet().size
    }

    private fun draft(slot: Int) = TeamDraft(idOf(slot), colorNames[slot], TeamPalette.hex[slot])

    private fun idOf(slot: Int) = "team-${slot + 1}"

    private fun slotOf(id: String): Int = (id.removePrefix("team-").toIntOrNull()?.minus(1) ?: 0).coerceIn(0, MAX_TEAMS - 1)
}
