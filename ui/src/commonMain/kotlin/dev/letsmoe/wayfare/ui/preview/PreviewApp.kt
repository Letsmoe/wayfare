package dev.letsmoe.wayfare.ui.preview

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import dev.letsmoe.wayfare.ui.WayfareApp

/**
 * The whole app running on canned data: five games in every phase, a map around Berlin, fake stations
 * and districts. For a desktop preview window or a UI test; no engine or network is involved.
 *
 * @param name the player's name; blank starts at the first-run screen.
 */
@Composable
fun PreviewApp(name: String = "Ana") {
    val wayfare = remember(name) { PreviewWayfare(name) }
    val platform = remember { PreviewPlatform() }
    WayfareApp(wayfare, platform)
}
