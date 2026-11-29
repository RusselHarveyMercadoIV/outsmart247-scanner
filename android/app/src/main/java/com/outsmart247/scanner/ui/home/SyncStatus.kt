package com.outsmart247.scanner.ui.home

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.outsmart247.scanner.AppContainer
import com.outsmart247.scanner.data.remote.ApiException
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import android.text.format.DateUtils

data class SyncStatus(
    val configured: Boolean = false,
    val productCount: Int = 0,
    val lastSyncedAt: Long = 0,
    val pendingUploads: Int = 0,
    val failedUploads: Int = 0,
    val syncing: Boolean = false,
    val error: String? = null,
)

/** Sync status + "Sync now" shared by the scan screen. */
class SyncViewModel(private val c: AppContainer) : ViewModel() {
    private val syncing = MutableStateFlow(false)
    private val error = MutableStateFlow<String?>(null)
    val messages = MutableSharedFlow<String>(extraBufferCapacity = 4)

    val state = combine(c.settings.settings, c.products.count, c.outbox.all, syncing, error) { s, count, queued, busy, err ->
        SyncStatus(s.endpoint.isConfigured, count, s.lastSyncedAt, queued.count { !it.failed }, queued.count { it.failed }, busy, err)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SyncStatus())

    init {
        // First launch: download products right away so problems (e.g. HTTP 401) are shown, not hidden in the background.
        viewModelScope.launch {
            if (c.settings.current().endpoint.isConfigured && c.products.count.first() == 0) sync(quiet = true)
        }
    }

    /** Sends queued sales/GCash, then refreshes products from the sheet. */
    fun sync(quiet: Boolean = false) {
        if (syncing.value) return
        viewModelScope.launch {
            syncing.value = true
            try {
                val flush = c.outbox.flush()
                val n = c.products.sync()
                error.value = null
                if (!quiet) messages.emit(buildString {
                    append("Synced $n products")
                    if (flush.sent > 0) append(", uploaded ${flush.sent} pending")
                    if (flush.remaining > 0) append(" — ${flush.remaining} still waiting")
                })
            } catch (e: ApiException) {
                error.value = e.message ?: e.code
            } catch (e: Exception) {
                error.value = "Sync failed: ${e.message ?: "no connection"}"
            } finally {
                syncing.value = false
            }
        }
    }

    companion object {
        fun factory(c: AppContainer) = viewModelFactory { initializer { SyncViewModel(c) } }
    }
}

/** One-line sync status with a sync button; expands to show errors. */
@Composable
fun SyncStatusBar(state: SyncStatus, onSync: () -> Unit, onSetup: () -> Unit, onUploads: () -> Unit, modifier: Modifier = Modifier) {
    Surface(modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surfaceContainer, shape = MaterialTheme.shapes.medium) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
            if (!state.configured) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Not connected to the sheet", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    FilledTonalButton(onClick = onSetup) { Text("Settings") }
                }
                return@Column
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                val last = if (state.lastSyncedAt == 0L) "not synced yet"
                else "synced " + DateUtils.getRelativeTimeSpanString(state.lastSyncedAt, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS)
                Text(
                    buildString {
                        append("${state.productCount} products · $last")
                        if (state.pendingUploads > 0) append(" · ${state.pendingUploads} waiting to upload")
                    },
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (state.syncing) {
                    CircularProgressIndicator(Modifier.padding(12.dp).size(20.dp), strokeWidth = 2.dp)
                } else {
                    IconButton(onClick = onSync) { Icon(Icons.Filled.Sync, contentDescription = "Sync now") }
                }
            }
            if (state.failedUploads > 0 || state.pendingUploads > 0) {
                TextButton(onClick = onUploads) {
                    if (state.failedUploads > 0) Text("${state.failedUploads} rejected by the sheet — review", color = MaterialTheme.colorScheme.error)
                    else Text("View waiting uploads")
                }
            }
            state.error?.let {
                Spacer(Modifier.width(4.dp))
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
        }
    }
}
