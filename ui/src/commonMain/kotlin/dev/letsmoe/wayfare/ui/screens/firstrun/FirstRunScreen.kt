package dev.letsmoe.wayfare.ui.screens.firstrun

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.letsmoe.wayfare.ui.components.PrimaryButton
import dev.letsmoe.wayfare.ui.components.WayfareTextField
import dev.letsmoe.wayfare.ui.theme.WayfareTheme

/** Shown once, before anything else: the name other players will see. */
@Composable
fun FirstRunScreen(
    onSave: (name: String) -> Unit,
    saving: Boolean = false,
) {
    var name by remember { mutableStateOf("") }
    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .imePadding()
                .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.Start,
    ) {
        Text("Wayfare", style = MaterialTheme.typography.displaySmall)
        Text(
            "Real-world games with your friends: hide and seek across a city, claiming regions, bingo.",
            style = MaterialTheme.typography.bodyLarge,
            color = WayfareTheme.colors.textMuted,
            modifier = Modifier.padding(top = 8.dp, bottom = 32.dp),
        )
        WayfareTextField(
            value = name,
            onValueChange = { name = it },
            label = "Your name",
            supportingText = "Other players in your games see it. You can change it in the settings.",
            modifier = Modifier.fillMaxWidth(),
        )
        PrimaryButton(
            "Continue",
            onClick = { onSave(name.trim()) },
            enabled = name.isNotBlank(),
            loading = saving,
            modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
        )
    }
}
