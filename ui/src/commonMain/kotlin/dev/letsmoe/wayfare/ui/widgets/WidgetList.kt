package dev.letsmoe.wayfare.ui.widgets

import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import dev.letsmoe.wayfare.session.model.GameScreen
import dev.letsmoe.wayfare.session.model.Widget

/** Adds one list item per widget, in the order the game gave them. */
fun LazyListScope.widgetItems(
    widgets: List<Widget>,
    context: GameContext,
) {
    items(widgets.size, key = { index -> "widget-$index-${widgets[index]::class.simpleName}" }) { index ->
        WidgetView(widgets[index], context)
    }
}

/** The standard component for a widget. A new widget type in the model must be added here. */
@Composable
fun WidgetView(
    widget: Widget,
    context: GameContext,
) {
    when (widget) {
        is Widget.Header -> HeaderWidget(widget)
        is Widget.Text -> TextWidget(widget)
        is Widget.Timer -> TimerWidget(widget)
        is Widget.Map -> MapWidget(widget, context)
        is Widget.Actions -> ActionsWidget(widget, context)
        is Widget.Hand -> HandWidget(widget, context)
        is Widget.Card -> CardWidget(widget)
        is Widget.Questions -> QuestionsWidget(widget, context)
        is Widget.Claims -> ClaimsWidget(widget, context)
        is Widget.Scoreboard -> ScoreboardWidget(widget, context.screen)
        is Widget.Bingo -> BingoWidget(widget, context.screen)
    }
}

/** A team's name, or a player's, for an id that may be either (the model does not say which). */
internal fun GameScreen.whoName(id: String?): String =
    teams.firstOrNull { it.id == id }?.name ?: players.firstOrNull { it.id == id }?.name ?: id.orEmpty().take(ID_PREFIX)

private const val ID_PREFIX = 8
