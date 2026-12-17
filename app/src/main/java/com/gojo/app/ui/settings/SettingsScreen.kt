package com.gojo.app.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import com.gojo.app.data.ArenaApi
import com.gojo.app.ui.chat.ChatUiState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    state: ChatUiState,
    onSave: (String) -> Unit,
    onRemove: () -> Unit,
    onBack: () -> Unit,
) {
    // Deliberately plain `remember` (not rememberSaveable) so the key is never written to saved instance state.
    var keyText by remember { mutableStateOf("") }

    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                title = { Text("API settings") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier.padding(padding).padding(16.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(16.dp),
        ) {
            Text("Endpoint", style = MaterialTheme.typography.labelLarge)
            Text(ArenaApi.BASE_URL, color = MaterialTheme.colorScheme.onSurfaceVariant)

            Text(
                if (state.hasKey) "An API key is saved on this device (encrypted with the Android Keystore). " +
                    "Enter a new one below to replace it."
                else "No API key saved yet. Paste your Arena API key below.",
            )

            OutlinedTextField(
                value = keyText,
                onValueChange = { keyText = it },
                label = { Text("Arena API key") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                modifier = Modifier.fillMaxWidth(),
            )

            Button(
                onClick = {
                    onSave(keyText)
                    keyText = ""
                },
                enabled = keyText.isNotBlank() && !state.settingsBusy,
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (state.settingsBusy) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                } else {
                    Text("Save & test connection")
                }
            }

            state.settingsStatus?.let {
                Text(
                    it.message,
                    color = if (it.isError) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.primary,
                )
            }

            if (state.hasKey) {
                OutlinedButton(
                    onClick = onRemove,
                    enabled = !state.settingsBusy,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Remove saved key") }
            }
        }
    }
}
