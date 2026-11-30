package com.outsmart247.scanner.ui.settings

import com.outsmart247.scanner.ui.common.Cue
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Switch
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.outsmart247.scanner.AppContainer
import com.outsmart247.scanner.BuildConfig
import com.outsmart247.scanner.data.UpdateState
import com.outsmart247.scanner.data.remote.ApiException
import com.outsmart247.scanner.data.settings.AppSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

class SettingsViewModel(private val c: AppContainer) : ViewModel() {
    val status = MutableStateFlow<String?>(null)
    val busy = MutableStateFlow(false)

    suspend fun load() = c.settings.current()

    /**
     * Saves the fields (blank = use the connection built into the app), checks the connection with a ping,
     * and downloads products on success.
     */
    fun saveAndTest(url: String, key: String) {
        viewModelScope.launch {
            busy.value = true
            status.value = "Connecting…"
            val endpoint = AppSettings(webAppUrl = url.trim(), apiKey = key.trim()).endpoint
            try {
                val ping = c.api.ping(endpoint)
                c.settings.saveConnection(url, key)
                status.value = "Connected to \"${ping.sheetTitle}\". Downloading products…"
                val n = c.products.sync()
                status.value = "Connected to \"${ping.sheetTitle}\" — $n products downloaded."
            } catch (e: ApiException) {
                c.feedback.play(Cue.ERROR)
                status.value = when (e.code) {
                    "UNAUTHORIZED" -> "Wrong API key."
                    else -> e.message
                }
            } catch (e: Exception) {
                c.feedback.play(Cue.ERROR)
                status.value = "Couldn't reach the web app: ${e.message ?: "no connection"}"
            } finally {
                busy.value = false
            }
        }
    }

    companion object {
        fun factory(c: AppContainer) = viewModelFactory { initializer { SettingsViewModel(c) } }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(container: AppContainer, onBack: () -> Unit) {
    val vm: SettingsViewModel = viewModel(factory = SettingsViewModel.factory(container))
    var url by remember { mutableStateOf("") }
    var key by remember { mutableStateOf("") }
    var showKey by remember { mutableStateOf(false) }
    val status by vm.status.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        val s = vm.load()
        url = s.webAppUrl
        key = s.apiKey
    }

    Scaffold(topBar = {
        TopAppBar(
            title = { Text("Settings") },
            navigationIcon = {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
            },
        )
    }) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).padding(16.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Sounds and vibration", style = MaterialTheme.typography.titleMedium)
            val sounds by container.feedback.sounds.collectAsStateWithLifecycle()
            val vibration by container.feedback.vibration.collectAsStateWithLifecycle()
            SwitchRow("Sounds", sounds, container.feedback::setSounds)
            SwitchRow("Vibration", vibration, container.feedback::setVibration)
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            Text("Google Sheet connection", style = MaterialTheme.typography.titleMedium)
            Text(
                if (AppSettings.hasBuiltInConnection)
                    "This app comes with the store's connection built in. Leave both fields empty to use it, " +
                        "or fill them in to connect to a different web app."
                else
                    "Paste the Web app URL and API key from the Apps Script setup (see backend/README.md).",
                style = MaterialTheme.typography.bodyMedium,
            )
            OutlinedTextField(
                value = url, onValueChange = { url = it },
                label = { Text("Web app URL") },
                placeholder = { Text("https://script.google.com/macros/s/…/exec") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = key, onValueChange = { key = it },
                label = { Text("API key") },
                singleLine = true,
                visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth(),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { vm.saveAndTest(url, key) }, enabled = !busy && (AppSettings.hasBuiltInConnection || (url.isNotBlank() && key.isNotBlank()))) {
                    Text(if (url.isBlank() && key.isBlank()) "Test connection" else "Save & test connection")
                }
                OutlinedButton(onClick = { showKey = !showKey }) { Text(if (showKey) "Hide key" else "Show key") }
            }
            status?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }

            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            Text("App version", style = MaterialTheme.typography.titleMedium)
            Text("Version ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.bodyMedium)
            if (container.updater.isEnabled) {
                val update by container.updater.state.collectAsStateWithLifecycle()
                val scope = rememberCoroutineScope()
                OutlinedButton(onClick = { scope.launch { container.updater.check(force = true) } }) {
                    Text("Check for updates")
                }
                Text(
                    when (val u = update) {
                        is UpdateState.UpToDate -> "Up to date."
                        is UpdateState.Failed -> u.message
                        else -> "An update is available — see the home screen."
                    },
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

@Composable
private fun SwitchRow(label: String, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(on, role = Role.Switch, onValueChange = onChange).heightIn(min = 56.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Switch(on, onCheckedChange = null)
    }
}
