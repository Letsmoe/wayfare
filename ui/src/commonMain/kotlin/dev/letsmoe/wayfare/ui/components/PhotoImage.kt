package dev.letsmoe.wayfare.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.letsmoe.wayfare.engine.Value
import dev.letsmoe.wayfare.engine.table
import dev.letsmoe.wayfare.engine.text
import dev.letsmoe.wayfare.ui.theme.SurfaceHover
import org.jetbrains.compose.resources.decodeToImageBitmap
import kotlin.io.encoding.Base64

/** Shows a JPEG as a rounded square thumbnail; a grey square if the bytes cannot be decoded. */
@Composable
fun PhotoImage(
    jpeg: ByteArray,
    modifier: Modifier = Modifier,
    size: Dp = 72.dp,
) {
    val bitmap = remember(jpeg) { runCatching { jpeg.decodeToImageBitmap() }.getOrNull() }
    Box(
        modifier = modifier.size(size).clip(RoundedCornerShape(14.dp)).background(SurfaceHover),
        contentAlignment = Alignment.Center,
    ) {
        if (bitmap != null) {
            Image(bitmap, contentDescription = "Photo", contentScale = ContentScale.Crop, modifier = Modifier.size(size))
        }
    }
}

/**
 * The JPEG thumbnail inside a logged event that carries a photo, or null: events keep it at
 * `args.photo.thumb` as base64 (see `GameSession.eventBody`).
 */
fun photoThumbnail(eventBody: Value?): ByteArray? {
    val thumb =
        eventBody
            ?.table
            ?.get("args")
            ?.table
            ?.get("photo")
            ?.table
            ?.get("thumb")
            ?.text ?: return null
    return runCatching { Base64.decode(thumb) }.getOrNull()
}
