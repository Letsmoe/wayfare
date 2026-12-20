package dev.letsmoe.wayfare.ui.forms

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.letsmoe.wayfare.session.model.CardItem
import dev.letsmoe.wayfare.session.model.Field
import dev.letsmoe.wayfare.session.model.LatLon
import dev.letsmoe.wayfare.session.model.Option
import dev.letsmoe.wayfare.ui.components.PhotoImage
import dev.letsmoe.wayfare.ui.components.SecondaryButton
import dev.letsmoe.wayfare.ui.components.WayfareTextField
import dev.letsmoe.wayfare.ui.format.formatLatLon
import dev.letsmoe.wayfare.ui.icons.WayfareIcons
import dev.letsmoe.wayfare.ui.map.MapScene
import dev.letsmoe.wayfare.ui.map.PointPickerDialog
import dev.letsmoe.wayfare.ui.theme.Border
import dev.letsmoe.wayfare.ui.theme.Ink
import dev.letsmoe.wayfare.ui.theme.SurfaceRaised
import dev.letsmoe.wayfare.ui.theme.WayfareTheme
import dev.letsmoe.wayfare.ui.widgets.GameActions
import kotlinx.coroutines.launch

/** More options than this get a search box. */
const val SEARCHABLE_OPTION_COUNT = 12

private val SearchableListHeight = 280.dp

/** What a form field needs from the game around it. */
class FieldEnvironment(
    val actions: GameActions,
    val myLocation: LatLon?,
    /** The map the player sees, drawn under a point picker for orientation. */
    val baseMap: MapScene,
)

/** The input for one [field]: the right control for its kind. */
@Composable
fun FieldInput(
    field: Field,
    form: FormState,
    environment: FieldEnvironment,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(field.label, style = MaterialTheme.typography.titleSmall)
        when (field) {
            is Field.Choice -> ChoiceInput(field, form)
            is Field.Station -> StationInput(field, form)
            is Field.Text -> TextInput(field, form)
            is Field.Number -> NumberInput(field, form)
            is Field.Photo -> PhotoInput(field, form, environment.actions)
            is Field.Point -> PointInput(field, form, environment)
            is Field.Cards -> CardsInput(field, form)
        }
    }
}

@Composable
private fun TextInput(
    field: Field.Text,
    form: FormState,
) {
    val text = (form.valueOf(field) as? FieldValue.Typed)?.text.orEmpty()
    WayfareTextField(text, { form.type(field, it) }, label = field.label, modifier = Modifier.fillMaxWidth())
}

@Composable
private fun NumberInput(
    field: Field.Number,
    form: FormState,
) {
    val text = (form.valueOf(field) as? FieldValue.Typed)?.text.orEmpty()
    val range =
        when {
            field.min != null && field.max != null -> "Between ${field.min} and ${field.max}"
            field.min != null -> "At least ${field.min}"
            field.max != null -> "At most ${field.max}"
            else -> null
        }
    WayfareTextField(
        value = text,
        onValueChange = { form.type(field, it) },
        label = field.label,
        keyboardType = KeyboardType.Number,
        supportingText = range,
        isError = text.isNotEmpty() && form.numberOf(field) == null,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun StationInput(
    field: Field.Station,
    form: FormState,
) {
    // TODO(session): the typed view model has no list of stations, so unless the form was given one the
    // player types the station's id or name. Offering them as choices needs the stations in :session.
    if (form.stations != null) {
        ChoiceList(form.stations, selected = form.valueOf(field), onSelect = { form.choose(field, it.value) })
    } else {
        TextInput(Field.Text(field.name, field.label), form)
    }
}

@Composable
private fun ChoiceInput(
    field: Field.Choice,
    form: FormState,
) {
    ChoiceList(field.options, selected = form.valueOf(field), onSelect = { form.choose(field, it.value) })
}

/**
 * The options as selectable rows, grouped under their group names. Long lists scroll in a box of
 * their own with a search field above.
 */
@Composable
private fun ChoiceList(
    options: List<Option>,
    selected: FieldValue?,
    onSelect: (Option) -> Unit,
) {
    var query by remember { mutableStateOf("") }
    val searchable = options.size > SEARCHABLE_OPTION_COUNT
    val shown = remember(options, query) { filterOptions(options, query) }
    val chosen = (selected as? FieldValue.Chosen)?.value
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (searchable) {
            WayfareTextField(query, { query = it }, label = "Search", modifier = Modifier.fillMaxWidth())
        }
        if (searchable) {
            LazyColumn(Modifier.height(SearchableListHeight), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items(shown) { option -> OptionRow(option, option.value == chosen, onSelect) }
            }
        } else {
            groupedOptions(shown).forEach { (group, members) ->
                if (group != null) Text(group, style = MaterialTheme.typography.labelMedium, color = WayfareTheme.colors.textMuted)
                members.forEach { option -> OptionRow(option, option.value == chosen, onSelect) }
            }
        }
    }
}

/** The options whose label or group contains [query], ignoring case. */
fun filterOptions(
    options: List<Option>,
    query: String,
): List<Option> {
    val needle = query.trim().lowercase()
    if (needle.isEmpty()) return options
    return options.filter { needle in it.label.lowercase() || needle in it.group.orEmpty().lowercase() }
}

/** The options in the order of their first appearance, bundled by group; options without a group come first. */
fun groupedOptions(options: List<Option>): List<Pair<String?, List<Option>>> =
    options
        .groupBy { it.group }
        .entries
        .sortedBy { it.key != null }
        .map { it.key to it.value }

@Composable
private fun OptionRow(
    option: Option,
    selected: Boolean,
    onSelect: (Option) -> Unit,
) {
    Surface(
        onClick = { onSelect(option) },
        shape = RoundedCornerShape(14.dp),
        color = if (selected) Ink else SurfaceRaised,
        border = BorderStroke(1.dp, if (selected) Ink else Border),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            option.label,
            style = MaterialTheme.typography.bodyMedium,
            color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
        )
    }
}

@Composable
private fun PhotoInput(
    field: Field.Photo,
    form: FormState,
    actions: GameActions,
) {
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    val photo = form.valueOf(field) as? FieldValue.Photo
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        if (photo != null) PhotoImage(photo.jpeg)
        SecondaryButton(
            text = if (photo == null) "Take photo" else "Retake",
            icon = WayfareIcons.Camera,
            loading = busy,
            onClick = {
                scope.launch {
                    busy = true
                    actions.takePhoto()?.let { form.setPhoto(field, it) }
                    busy = false
                }
            },
        )
    }
}

@Composable
private fun PointInput(
    field: Field.Point,
    form: FormState,
    environment: FieldEnvironment,
) {
    var picking by remember { mutableStateOf(false) }
    val spot = (form.valueOf(field) as? FieldValue.Spot)?.position
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        SecondaryButton(
            text = if (spot == null) "Choose on map" else "Move point",
            icon = WayfareIcons.Pin,
            onClick = { picking = true },
        )
        if (spot != null) {
            Text(formatLatLon(spot.latE6, spot.lonE6), style = MaterialTheme.typography.bodySmall)
        }
    }
    if (picking) {
        PointPickerDialog(
            title = field.label,
            initial = spot ?: environment.myLocation,
            base = environment.baseMap,
            myLocation = environment.myLocation,
            onConfirm = {
                form.setSpot(field, it)
                picking = false
            },
            onDismiss = { picking = false },
        )
    }
}

@Composable
private fun CardsInput(
    field: Field.Cards,
    form: FormState,
) {
    val picked = form.pickedCards(field)
    val hint = field.count?.let { "Choose $it (${picked.size} chosen)" } ?: "Choose any number (${picked.size} chosen)"
    Text(hint, style = MaterialTheme.typography.bodySmall, color = WayfareTheme.colors.textMuted)
    if (form.hand.isEmpty()) {
        Text("You have no cards.", style = MaterialTheme.typography.bodyMedium, color = WayfareTheme.colors.textMuted)
    }
    form.hand.forEach { card -> CardChoiceRow(card, card.uid in picked) { form.toggleCard(field, card.uid) } }
}

@Composable
private fun CardChoiceRow(
    card: CardItem,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = if (selected) Ink else SurfaceRaised,
        border = BorderStroke(1.dp, if (selected) Ink else Border),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            val color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
            if (selected) Icon(WayfareIcons.Check, contentDescription = "Chosen", tint = color, modifier = Modifier.size(18.dp))
            Text(card.title, style = MaterialTheme.typography.bodyMedium, color = color)
        }
    }
}
