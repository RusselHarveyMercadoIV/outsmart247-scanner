package com.outsmart247.scanner.ui.home

import com.outsmart247.scanner.ui.common.Cue
import com.outsmart247.scanner.ui.theme.Charcoal
import com.outsmart247.scanner.ui.theme.GreenBright
import com.outsmart247.scanner.ui.theme.Yellow
import com.outsmart247.scanner.ui.common.Dot
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
                if (!quiet) c.feedback.play(Cue.ERROR)
                error.value = e.message ?: e.code
            } catch (e: Exception) {
                if (!quiet) c.feedback.play(Cue.ERROR)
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

/** Sync status over the camera; tap to sync now. */
@Composable
fun SyncPill(state: SyncStatus, onClick: () -> Unit) {
    val ok = state.configured && state.error == null && state.failedUploads == 0
    Surface(onClick = onClick, color = Charcoal.copy(alpha = 0.6f), contentColor = Color.White, shape = CircleShape) {
        Row(
            Modifier.heightIn(min = 40.dp).padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (state.syncing) CircularProgressIndicator(Modifier.size(14.dp), color = Color.White, strokeWidth = 2.dp)
            else Dot(if (ok) GreenBright else Yellow)
            Text(
                when {
                    !state.configured -> "Not connected"
                    state.syncing -> "Syncing"
                    state.error != null -> "Sync problem"
                    state.pendingUploads > 0 -> "${state.pendingUploads} to upload"
                    state.lastSyncedAt == 0L -> "Not synced yet"
                    else -> "Sheet synced"
                },
                style = MaterialTheme.typography.labelMedium,
            )
        }
    }
}

/** Shown only when something needs attention. */
@Composable
fun SyncNotice(state: SyncStatus, onUploads: () -> Unit) {
    state.error?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error) }
    if (state.failedUploads > 0) {
        TextButton(onClick = onUploads) { Text("${state.failedUploads} rejected by the sheet. Review", color = MaterialTheme.colorScheme.error) }
    } else if (state.pendingUploads > 0) {
        TextButton(onClick = onUploads) { Text("View waiting uploads") }
    }
}
