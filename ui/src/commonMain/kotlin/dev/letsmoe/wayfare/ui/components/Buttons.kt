package dev.letsmoe.wayfare.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import dev.letsmoe.wayfare.ui.theme.OnInk
import dev.letsmoe.wayfare.ui.theme.SurfaceHover
import dev.letsmoe.wayfare.ui.theme.TextPrimary

private val ButtonShape = RoundedCornerShape(20.dp)
private val ButtonHeight = 52.dp

/** The main button of a screen: near-white with dark text. Shows a spinner while [loading]. */
@Composable
fun PrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    loading: Boolean = false,
) {
    Button(
        onClick = onClick,
        modifier = modifier.defaultMinSize(minHeight = ButtonHeight),
        enabled = enabled && !loading,
        shape = ButtonShape,
        colors =
            ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = OnInk,
                disabledContainerColor = SurfaceHover,
                disabledContentColor = Color.White.copy(alpha = 0.4f),
            ),
    ) {
        ButtonContent(text, icon, loading, OnInk)
    }
}

/** A quieter button on a raised surface, for everything that is not the main thing to do. */
@Composable
fun SecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    loading: Boolean = false,
    contentColor: Color = TextPrimary,
) {
    Button(
        onClick = onClick,
        modifier = modifier.defaultMinSize(minHeight = ButtonHeight),
        enabled = enabled && !loading,
        shape = ButtonShape,
        colors =
            ButtonDefaults.buttonColors(
                containerColor = SurfaceHover,
                contentColor = contentColor,
                disabledContainerColor = SurfaceHover.copy(alpha = 0.5f),
                disabledContentColor = Color.White.copy(alpha = 0.4f),
            ),
    ) {
        ButtonContent(text, icon, loading, contentColor)
    }
}

/** A plain text button for small, optional actions. */
@Composable
fun QuietButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    color: Color = MaterialTheme.colorScheme.onSurface,
) {
    TextButton(onClick = onClick, modifier = modifier, enabled = enabled) {
        Text(text, color = color, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
private fun RowScope.ButtonContent(
    text: String,
    icon: ImageVector?,
    loading: Boolean,
    color: Color,
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (loading) {
            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = color)
        } else if (icon != null) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp), tint = color)
        }
        Text(text, style = MaterialTheme.typography.labelLarge, color = color)
    }
}
