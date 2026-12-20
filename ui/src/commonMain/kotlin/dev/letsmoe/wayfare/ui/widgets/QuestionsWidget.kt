package dev.letsmoe.wayfare.ui.widgets

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.letsmoe.wayfare.session.model.QuestionItem
import dev.letsmoe.wayfare.session.model.Widget
import dev.letsmoe.wayfare.ui.components.Chip
import dev.letsmoe.wayfare.ui.components.PhotoImage
import dev.letsmoe.wayfare.ui.components.SecondaryButton
import dev.letsmoe.wayfare.ui.components.SurfaceCard
import dev.letsmoe.wayfare.ui.components.photoThumbnail
import dev.letsmoe.wayfare.ui.theme.Danger
import dev.letsmoe.wayfare.ui.theme.Warning
import dev.letsmoe.wayfare.ui.theme.WayfareTheme

/**
 * The game's action that answers a question. The model carries the answer buttons but not the name
 * of the action behind them, so this follows the convention of the built-in games.
 * TODO(session): let `ui.questions` items name their action, and parse it into [QuestionItem].
 */
private const val ANSWER_ACTION = "answer"

private const val VETOED = "vetoed"

/** The questions asked between teams, with answer buttons where the player may answer. */
@Composable
fun QuestionsWidget(
    widget: Widget.Questions,
    context: GameContext,
) {
    val runner = rememberActionRunner(context)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        widget.title?.let { Text(it, style = MaterialTheme.typography.titleMedium) }
        if (widget.items.isEmpty()) {
            Text("No questions yet.", style = MaterialTheme.typography.bodyMedium, color = WayfareTheme.colors.textMuted)
        }
        widget.items.forEach { question -> QuestionCard(question, context, runner) }
    }
    runner.Host()
}

@Composable
private fun QuestionCard(
    question: QuestionItem,
    context: GameContext,
    runner: ActionRunner,
) {
    SurfaceCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (question.category.isNotBlank()) Chip(question.category, WayfareTheme.colors.accent)
            question.askedBy?.let {
                Text(
                    "from ${context.screen.whoName(it)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = WayfareTheme.colors.textMuted,
                )
            }
        }
        Text(question.text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(top = 8.dp))
        if (question.answer == null) {
            question.deadline?.let { DeadlineText("Answer in", it, Modifier.padding(top = 4.dp)) }
        } else {
            AnswerLine(question, context)
        }
        if (question.answerable) AnswerButtons(question, runner)
    }
}

@Composable
private fun AnswerLine(
    question: QuestionItem,
    context: GameContext,
) {
    Row(
        Modifier.padding(top = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val vetoed = question.answer == VETOED
        Text(
            if (vetoed) "Vetoed" else "Answer: ${question.answer}",
            style = MaterialTheme.typography.titleSmall,
        )
        if (vetoed) Chip("vetoed", Danger)
        if (!vetoed && question.onTime == false) Chip("late", Warning)
    }
    val photo = question.answerEvent?.let { photoThumbnail(context.actions.eventBody(it)) }
    if (photo != null) PhotoImage(photo, Modifier.padding(top = 8.dp), size = 120.dp)
}

@Composable
private fun AnswerButtons(
    question: QuestionItem,
    runner: ActionRunner,
) {
    FlowRow(
        Modifier.padding(top = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (question.answers.isNotEmpty()) {
            question.answers.forEach { answer ->
                SecondaryButton(
                    text = answer.replaceFirstChar(Char::uppercase),
                    enabled = !runner.busy,
                    onClick = { runner.start(presetAction(ANSWER_ACTION, answer, "question" to question.id, "answer" to answer)) },
                )
            }
        } else if (question.fields.isNotEmpty()) {
            SecondaryButton(
                text = "Answer",
                enabled = !runner.busy,
                onClick = {
                    runner.start(presetAction(ANSWER_ACTION, "Answer", "question" to question.id, fields = question.fields, primary = true))
                },
            )
        }
    }
}
