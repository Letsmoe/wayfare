package dev.letsmoe.wayfare.ui.forms

import androidx.compose.runtime.mutableStateMapOf
import dev.letsmoe.wayfare.engine.Value
import dev.letsmoe.wayfare.engine.tableOf
import dev.letsmoe.wayfare.session.model.CardItem
import dev.letsmoe.wayfare.session.model.Field
import dev.letsmoe.wayfare.session.model.LatLon
import dev.letsmoe.wayfare.session.model.Option

/** What the player has entered for one field. */
sealed interface FieldValue {
    data class Chosen(
        val value: Value,
    ) : FieldValue

    data class Typed(
        val text: String,
    ) : FieldValue

    /** A photo that was taken and attached; [jpeg] is kept to show a thumbnail. */
    class Photo(
        val value: Value,
        val jpeg: ByteArray,
    ) : FieldValue

    data class Spot(
        val position: LatLon,
    ) : FieldValue

    /** The uids of the chosen hand cards, in the order they were picked. */
    data class Picked(
        val uids: List<String>,
    ) : FieldValue
}

/**
 * The state of an action's form: what the player has entered, whether it is complete, and the
 * arguments to send. Plain logic with no drawing, so it can be tested without a screen.
 *
 * @param hand the cards in the player's hand, from which `cards` fields pick.
 * @param stations the game's stations, if the view offers them; without them a `station` field is a
 *   text field.
 */
class FormState(
    val fields: List<Field>,
    val hand: List<CardItem> = emptyList(),
    val stations: List<Option>? = null,
) {
    private val entries = mutableStateMapOf<String, FieldValue>()

    init {
        // A choice always has an answer ready, so the player only changes it if they want to.
        for (field in fields) {
            val first = optionsOf(field)?.firstOrNull()
            if (first != null) entries[field.name] = FieldValue.Chosen(first.value)
        }
    }

    /** The options a choice-like field offers; null for fields that are not a choice. */
    fun optionsOf(field: Field): List<Option>? =
        when (field) {
            is Field.Choice -> field.options
            is Field.Station -> stations
            else -> null
        }

    fun valueOf(field: Field): FieldValue? = entries[field.name]

    fun choose(
        field: Field,
        value: Value,
    ) {
        entries[field.name] = FieldValue.Chosen(value)
    }

    fun type(
        field: Field,
        text: String,
    ) {
        entries[field.name] = FieldValue.Typed(text)
    }

    fun setPhoto(
        field: Field,
        photo: FieldValue.Photo,
    ) {
        entries[field.name] = photo
    }

    fun setSpot(
        field: Field,
        position: LatLon,
    ) {
        entries[field.name] = FieldValue.Spot(position)
    }

    /** The uids picked for a `cards` field. */
    fun pickedCards(field: Field): List<String> = (entries[field.name] as? FieldValue.Picked)?.uids.orEmpty()

    /**
     * Picks or drops a hand card. With an exact count, a full selection ignores further picks, except
     * for a count of one, where the new card replaces the old one like a radio button.
     */
    fun toggleCard(
        field: Field.Cards,
        uid: String,
    ) {
        val picked = pickedCards(field)
        val count = field.count
        val next =
            when {
                uid in picked -> picked - uid
                count == 1 -> listOf(uid)
                count != null && picked.size >= count -> picked
                else -> picked + uid
            }
        entries[field.name] = FieldValue.Picked(next)
    }

    /** Whether the form can be sent: every required field has a valid value. */
    val isComplete: Boolean
        get() = fields.all(::isFieldComplete)

    /** Whether [field] has a valid value, or can stay empty. */
    fun isFieldComplete(field: Field): Boolean {
        val entry = entries[field.name]
        return when (field) {
            is Field.Choice -> entry is FieldValue.Chosen
            is Field.Text -> !(entry as? FieldValue.Typed)?.text.isNullOrBlank()
            is Field.Number -> numberOf(field) != null
            is Field.Photo -> entry is FieldValue.Photo || isOptional(field)
            is Field.Point -> entry is FieldValue.Spot || isOptional(field)
            is Field.Cards -> cardsComplete(field)
            is Field.Station -> if (stations != null) entry is FieldValue.Chosen else !(entry as? FieldValue.Typed)?.text.isNullOrBlank()
        }
    }

    /** The number typed into a `number` field, or null if it is missing, not a whole number or out of range. */
    fun numberOf(field: Field.Number): Long? {
        val number = (entries[field.name] as? FieldValue.Typed)?.text?.trim()?.toLongOrNull() ?: return null
        val min = field.min
        val max = field.max
        val inRange = (min == null || number >= min) && (max == null || number <= max)
        return number.takeIf { inRange }
    }

    private fun cardsComplete(field: Field.Cards): Boolean {
        val picked = pickedCards(field).size
        val count = field.count
        return if (count != null) picked == count else picked > 0 || isOptional(field)
    }

    /** The arguments of the filled fields, to be merged over the action's preset arguments. */
    fun args(): Map<String, Value> =
        buildMap {
            for (field in fields) {
                val value = argumentOf(field) ?: continue
                put(field.name, value)
            }
        }

    private fun argumentOf(field: Field): Value? =
        when (val entry = entries[field.name]) {
            is FieldValue.Chosen -> entry.value
            is FieldValue.Typed -> typedArgument(field, entry.text)
            is FieldValue.Photo -> entry.value
            is FieldValue.Spot -> tableOf("lat" to entry.position.latE6, "lon" to entry.position.lonE6)
            is FieldValue.Picked -> Value.Table(items = entry.uids.map { Value.Text(it) })
            null -> null
        }

    private fun typedArgument(
        field: Field,
        text: String,
    ): Value? =
        when (field) {
            is Field.Number -> numberOf(field)?.let { Value.Integer(it) }
            else -> text.trim().takeIf { it.isNotEmpty() }?.let { Value.Text(it) }
        }

    companion object {
        /**
         * Whether a field may stay empty. Fields have no "required" flag, so this follows what the
         * game's label says: "Photo (optional)", "Landmark (Closer questions only)".
         */
        fun isOptional(field: Field): Boolean {
            val label = field.label.lowercase()
            return "optional" in label || label.trimEnd().endsWith("only)")
        }
    }
}
