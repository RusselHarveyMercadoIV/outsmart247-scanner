package com.outsmart247.scanner.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.outsmart247.scanner.data.Updater
import com.outsmart247.scanner.data.UpdateState
import kotlinx.coroutines.launch

/** "Update available → Update" card; shows nothing when the app is up to date. */
@Composable
fun UpdateBanner(updater: Updater) {
    val state by updater.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var needsPermission by remember { mutableStateOf(false) }

    fun installOrAsk(file: java.io.File) {
        if (updater.canInstall()) {
            needsPermission = false
            updater.install(context, file)
        } else {
            needsPermission = true
            updater.openInstallPermissionSettings(context)
        }
    }

    val s = state
    if (s is UpdateState.UpToDate) return
    if (s is UpdateState.Failed && s.update == null) return // a failed background check isn't worth a banner

    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Update available", style = MaterialTheme.typography.titleMedium)
            when (s) {
                is UpdateState.Available -> {
                    Text("Version ${s.update.versionName} is ready.", style = MaterialTheme.typography.bodyMedium)
                    Button(onClick = { scope.launch { updater.download(s.update) } }) {
                        Icon(Icons.Filled.SystemUpdate, contentDescription = null)
                        Text("  Update")
                    }
                }
                is UpdateState.Downloading -> {
                    Text("Downloading… ${(s.progress * 100).toInt()}%", style = MaterialTheme.typography.bodyMedium)
                    LinearProgressIndicator(progress = { s.progress }, modifier = Modifier.fillMaxWidth())
                }
                is UpdateState.ReadyToInstall -> {
                    Text(
                        if (needsPermission) "Turn on \"Allow from this source\", come back, then tap Install."
                        else "Downloaded. Tap Install, then confirm on the next screen. Your data is kept.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Button(onClick = { installOrAsk(s.file) }) { Text("Install") }
                }
                is UpdateState.Failed -> {
                    Text(s.message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                    s.update?.let { u -> TextButton(onClick = { scope.launch { updater.download(u) } }) { Text("Try again") } }
                }
                UpdateState.UpToDate -> Unit
            }
        }
    }
}
