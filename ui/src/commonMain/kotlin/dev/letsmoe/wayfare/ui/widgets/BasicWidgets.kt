package dev.letsmoe.wayfare.ui.widgets

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.letsmoe.wayfare.session.model.Widget
import dev.letsmoe.wayfare.ui.components.Chip
import dev.letsmoe.wayfare.ui.components.SurfaceCard
import dev.letsmoe.wayfare.ui.format.formatDuration
import dev.letsmoe.wayfare.ui.theme.WayfareTheme
import dev.letsmoe.wayfare.ui.theme.color

/** The headline of the current phase: a big bold title and a muted line under it. */
@Composable
fun HeaderWidget(widget: Widget.Header) {
    Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        Text(widget.title, style = MaterialTheme.typography.headlineMedium)
        widget.subtitle?.let {
            Text(it, style = MaterialTheme.typography.bodyLarge, color = WayfareTheme.colors.textMuted)
        }
    }
}

/** A paragraph in the colour of its tone. */
@Composable
fun TextWidget(widget: Widget.Text) {
    Text(widget.text, style = MaterialTheme.typography.bodyLarge, color = widget.tone.color())
}

/**
 * A countdown to `at` or a count-up from `since`, ticking every second as `h:mm:ss`. A countdown
 * that has run out stays at zero.
 */
@Composable
fun TimerWidget(widget: Widget.Timer) {
    val now = rememberNowMillis()
    val at = widget.at
    val since = widget.since
    val millis =
        when {
            at != null -> at - now
            since != null -> now - since
            else -> 0L
        }
    SurfaceCard(Modifier.fillMaxWidth()) {
        Text(widget.label, style = MaterialTheme.typography.labelLarge, color = WayfareTheme.colors.textMuted)
        Text(formatDuration(millis), style = MaterialTheme.typography.displaySmall)
    }
}

/** One large card, such as the current challenge, under a band in the colour of its kind. */
@Composable
fun CardWidget(widget: Widget.Card) {
    val color = cardKindColor(widget.kind)
    SurfaceCard(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            widget.kind?.let { Chip(it.replaceFirstChar(Char::uppercase), color) }
            widget.value?.let { Chip("Value $it", WayfareTheme.colors.accent) }
        }
        Text(widget.title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(top = 12.dp))
        if (widget.text.isNotBlank()) {
            Text(
                widget.text,
                style = MaterialTheme.typography.bodyLarge,
                color = WayfareTheme.colors.textMuted,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
    }
}

/** A deadline as "Answer in 0:04:59", or "Time is up" once it has passed. */
@Composable
fun DeadlineText(
    prefix: String,
    deadline: Long,
    modifier: Modifier = Modifier,
) {
    val remaining = deadline - rememberNowMillis()
    val text = if (remaining > 0) "$prefix ${formatDuration(remaining)}" else "Time is up"
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = if (remaining > 0) WayfareTheme.colors.textMuted else WayfareTheme.colors.warning,
        modifier = modifier,
    )
}
