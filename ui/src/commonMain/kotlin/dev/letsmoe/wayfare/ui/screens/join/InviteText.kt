package dev.letsmoe.wayfare.ui.screens.join

/**
 * Picks the invite out of what the player pasted. People paste whole messages ("Join my game:
 * https://... see you there!"), so a link inside the text wins over the text itself.
 */
fun extractInvite(pasted: String): String {
    val text = pasted.trim()
    val link =
        text
            .split(Regex("\\s+"))
            .firstOrNull { token -> token.startsWith("wayfare://") || token.startsWith("https://") || token.startsWith("http://") }
    return (link ?: text).trimEnd('.', ',', ';', ')')
}
