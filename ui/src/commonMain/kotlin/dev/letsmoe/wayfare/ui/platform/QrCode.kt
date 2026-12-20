package dev.letsmoe.wayfare.ui.platform

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * Draws [text] as a QR code. Scanners need dark squares on a light ground with a quiet border, so
 * it is drawn black on white whatever the theme is.
 */
@Composable
fun QrCode(
    text: String,
    modifier: Modifier = Modifier,
) {
    val matrix = remember(text) { encodeQr(text) }
    Canvas(modifier.aspectRatio(1f).background(Color.White).padding(12.dp)) {
        val cell = size.width / matrix.size
        for (y in 0 until matrix.size) {
            for (x in 0 until matrix.size) {
                if (matrix.isDark(x, y)) {
                    // Slightly oversized squares hide hairline gaps between neighbours.
                    drawRect(Color.Black, Offset(x * cell, y * cell), Size(cell + 0.5f, cell + 0.5f))
                }
            }
        }
    }
}
