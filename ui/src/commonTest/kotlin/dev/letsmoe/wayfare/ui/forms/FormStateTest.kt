package dev.letsmoe.wayfare.ui.forms

import dev.letsmoe.wayfare.engine.Value
import dev.letsmoe.wayfare.engine.tableOf
import dev.letsmoe.wayfare.session.model.CardItem
import dev.letsmoe.wayfare.session.model.Field
import dev.letsmoe.wayfare.session.model.LatLon
import dev.letsmoe.wayfare.session.model.Option
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FormStateTest {
    private val hand = listOf("a", "b", "c").map { CardItem(it, "Card $it", "", null, emptyList()) }

    private fun options() = listOf("x", "y", "z").map { Option(Value.Text(it), it.uppercase(), null) }

    @Test
    fun aChoiceStartsOnItsFirstOption() {
        val field = Field.Choice("question", "Question", options())
        val form = FormState(listOf(field))
        assertTrue(form.isComplete)
        assertEquals(mapOf("question" to Value.Text("x")), form.args())
    }

    @Test
    fun choosingReplacesTheDefault() {
        val field = Field.Choice("question", "Question", options())
        val form = FormState(listOf(field))
        form.choose(field, Value.Text("z"))
        assertEquals(Value.Text("z"), form.args().getValue("question"))
    }

    @Test
    fun aChoiceWithoutOptionsCannotBeSent() {
        val form = FormState(listOf(Field.Choice("question", "Question", emptyList())))
        assertFalse(form.isComplete)
    }

    @Test
    fun cardsNeedTheExactCount() {
        val field = Field.Cards("discard", "Discard 2", 2)
        val form = FormState(listOf(field), hand)
        assertFalse(form.isComplete)
        form.toggleCard(field, "a")
        assertFalse(form.isComplete)
        form.toggleCard(field, "b")
        assertTrue(form.isComplete)
        assertEquals(Value.Table(items = listOf(Value.Text("a"), Value.Text("b"))), form.args().getValue("discard"))
    }

    @Test
    fun aFullSelectionIgnoresFurtherCards() {
        val field = Field.Cards("discard", "Discard 2", 2)
        val form = FormState(listOf(field), hand)
        listOf("a", "b", "c").forEach { form.toggleCard(field, it) }
        assertEquals(listOf("a", "b"), form.pickedCards(field))
        form.toggleCard(field, "a")
        form.toggleCard(field, "c")
        assertEquals(listOf("b", "c"), form.pickedCards(field))
    }

    @Test
    fun aSingleCardBehavesLikeARadioButton() {
        val field = Field.Cards("target", "Card to copy", 1)
        val form = FormState(listOf(field), hand)
        form.toggleCard(field, "a")
        form.toggleCard(field, "b")
        assertEquals(listOf("b"), form.pickedCards(field))
    }

    @Test
    fun cardsWithoutACountNeedAtLeastOne() {
        val field = Field.Cards("cards", "Cards to swap", null)
        val form = FormState(listOf(field), hand)
        assertFalse(form.isComplete)
        form.toggleCard(field, "c")
        assertTrue(form.isComplete)
    }

    @Test
    fun numbersMustBeWholeAndInRange() {
        val field = Field.Number("n", "How many", min = 1, max = 10)
        val form = FormState(listOf(field))
        assertFalse(form.isComplete)
        for (bad in listOf("", "abc", "1.5", "0", "11")) {
            form.type(field, bad)
            assertFalse(form.isComplete, "'$bad' should not be accepted")
        }
        form.type(field, " 7 ")
        assertTrue(form.isComplete)
        assertEquals(Value.Integer(7), form.args().getValue("n"))
    }

    @Test
    fun textMustNotBeBlank() {
        val field = Field.Text("note", "Note")
        val form = FormState(listOf(field))
        form.type(field, "   ")
        assertFalse(form.isComplete)
        form.type(field, " hello ")
        assertEquals(Value.Text("hello"), form.args().getValue("note"))
    }

    @Test
    fun optionalFieldsMayStayEmpty() {
        val photo = Field.Photo("photo", "Photo (optional)")
        val landmark = Field.Point("landmark", "Landmark (Closer questions only)")
        val required = Field.Photo("proof", "Photo")
        assertTrue(FormState(listOf(photo, landmark)).isComplete)
        assertFalse(FormState(listOf(required)).isComplete)
        assertTrue(FormState(listOf(photo)).args().isEmpty())
    }

    @Test
    fun aPointBecomesAMicrodegreeTable() {
        val field = Field.Point("landmark", "Landmark")
        val form = FormState(listOf(field))
        assertFalse(form.isComplete)
        form.setSpot(field, LatLon(52_520_000, 13_405_000))
        assertTrue(form.isComplete)
        assertEquals(tableOf("lat" to 52_520_000L, "lon" to 13_405_000L), form.args().getValue("landmark"))
    }

    @Test
    fun aStationIsTypedUnlessTheFormKnowsThem() {
        val field = Field.Station("station", "Station")
        assertFalse(FormState(listOf(field)).isComplete)
        val known = FormState(listOf(field), stations = options())
        assertTrue(known.isComplete)
        assertEquals(Value.Text("x"), known.args().getValue("station"))
    }

    @Test
    fun photoAttachmentIsSentAsItsValue() {
        val field = Field.Photo("photo", "Photo")
        val form = FormState(listOf(field))
        form.setPhoto(field, FieldValue.Photo(tableOf("blob" to "abc"), byteArrayOf(1, 2)))
        assertTrue(form.isComplete)
        assertEquals(tableOf("blob" to "abc"), form.args().getValue("photo"))
    }

    @Test
    fun longOptionListsAreSearchableAndGrouped() {
        val many =
            (1..20).map { Option(Value.Integer(it.toLong()), "Question $it", if (it <= 10) "Radar" else "Matching") } +
                Option(Value.Text("free"), "Free question", null)
        assertEquals(1, filterOptions(many, "free").size)
        assertEquals(10, filterOptions(many, "radar").size)
        assertEquals(many.size, filterOptions(many, "  ").size)
        val groups = groupedOptions(many)
        assertEquals(listOf(null, "Radar", "Matching"), groups.map { it.first })
        assertEquals(10, groups[1].second.size)
    }
}
