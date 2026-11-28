package com.outsmart247.scanner.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.LocalOffer
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.PointOfSale
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.outsmart247.scanner.AppContainer
import com.outsmart247.scanner.Routes
import com.outsmart247.scanner.data.remote.ApiException
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

data class HomeState(
    val configured: Boolean = false,
    val productCount: Int = 0,
    val lastSyncedAt: Long = 0,
    val pendingUploads: Int = 0,
    val syncing: Boolean = false,
)

class HomeViewModel(private val c: AppContainer) : ViewModel() {
    private val syncing = MutableStateFlow(false)
    val messages = MutableSharedFlow<String>(extraBufferCapacity = 4)

    val state = combine(c.settings.settings, c.products.count, c.outbox.pendingCount, syncing) { s, count, pending, busy ->
        HomeState(s.endpoint.isConfigured, count, s.lastSyncedAt, pending, busy)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeState())

    /** Sends queued sales/GCash, then refreshes products from the sheet. */
    fun sync() {
        if (syncing.value) return
        viewModelScope.launch {
            syncing.value = true
            try {
                val flush = c.outbox.flush()
                val n = c.products.sync()
                messages.emit(buildString {
                    append("Synced $n products")
                    if (flush.sent > 0) append(", uploaded ${flush.sent} pending")
                    if (flush.remaining > 0) append(" — ${flush.remaining} still waiting")
                })
            } catch (e: ApiException) {
                messages.emit(e.message ?: e.code)
            } catch (e: Exception) {
                messages.emit("Sync failed: ${e.message ?: "no connection"}")
            } finally {
                syncing.value = false
            }
        }
    }

    companion object {
        fun factory(c: AppContainer) = viewModelFactory { initializer { HomeViewModel(c) } }
    }
}

private data class Tile(val label: String, val icon: ImageVector, val route: String?)

private val tiles = listOf(
    Tile("Checkout", Icons.Filled.PointOfSale, null),
    Tile("Price Check", Icons.Filled.LocalOffer, null),
    Tile("Search", Icons.Filled.Search, Routes.SEARCH),
    Tile("Link Barcode", Icons.Filled.Link, null),
    Tile("GCash", Icons.Filled.AccountBalanceWallet, null),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(container: AppContainer, onNavigate: (String) -> Unit) {
    val vm: HomeViewModel = viewModel(factory = HomeViewModel.factory(container))
    val state by vm.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) { vm.messages.collect { snackbar.showSnackbar(it) } }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Outsmart247") },
                actions = {
                    IconButton(onClick = { onNavigate(Routes.SETTINGS) }) {
                        Icon(Icons.Filled.Settings, contentDescription = "Settings")
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(span = { GridItemSpan(2) }) {
                UpdateBanner(container.updater)
            }
            item(span = { GridItemSpan(2) }) {
                StatusCard(state, onSync = vm::sync, onSetup = { onNavigate(Routes.SETTINGS) })
            }
            items(tiles) { tile ->
                Card(
                    onClick = {
                        if (tile.route != null) onNavigate(tile.route)
                        else scope.launch { snackbar.showSnackbar("${tile.label} is coming in the next update") }
                    },
                    modifier = Modifier.aspectRatio(1.3f),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                ) {
                    Column(
                        Modifier.fillMaxSize().padding(12.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Icon(tile.icon, contentDescription = null, modifier = Modifier.size(36.dp))
                        Spacer(Modifier.padding(4.dp))
                        Text(tile.label, style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusCard(state: HomeState, onSync: () -> Unit, onSetup: () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (!state.configured) {
                Text("Not connected to your sheet yet", style = MaterialTheme.typography.titleMedium)
                Text("Open Settings and paste the web app URL and API key.", style = MaterialTheme.typography.bodyMedium)
                FilledTonalButton(onClick = onSetup) { Text("Open Settings") }
                return@Column
            }
            Text("${state.productCount} products on this phone", style = MaterialTheme.typography.titleMedium)
            val last = if (state.lastSyncedAt == 0L) "never" else
                DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(state.lastSyncedAt))
            Text("Last sync: $last · auto-syncs every 15 min", style = MaterialTheme.typography.bodyMedium)
            if (state.pendingUploads > 0) {
                Text(
                    "${state.pendingUploads} sale(s) waiting to upload",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                FilledTonalButton(onClick = onSync, enabled = !state.syncing) {
                    if (state.syncing) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    else Icon(Icons.Filled.Sync, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(if (state.syncing) "Syncing…" else "Sync now")
                }
            }
        }
    }
}
