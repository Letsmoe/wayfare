package dev.letsmoe.wayfare.ui.screens.game

import androidx.compose.ui.graphics.Color
import dev.letsmoe.wayfare.session.model.ConnectionState
import dev.letsmoe.wayfare.ui.theme.Danger
import dev.letsmoe.wayfare.ui.theme.Success
import dev.letsmoe.wayfare.ui.theme.Warning

/** How good the connection is, in one glance. */
internal enum class ConnectionLevel(
    val color: Color,
    val label: String,
) {
    Good(Success, "Connected"),
    Pending(Warning, "Sending"),
    Offline(Danger, "Offline"),
}

internal fun ConnectionState.level(): ConnectionLevel =
    when {
        relaysConnected == 0 -> ConnectionLevel.Offline
        unsentEvents > 0 -> ConnectionLevel.Pending
        else -> ConnectionLevel.Good
    }
