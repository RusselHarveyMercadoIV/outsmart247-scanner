package com.outsmart247.scanner.ui.scan

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.FlashlightOff
import androidx.compose.material.icons.filled.FlashlightOn
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.PointOfSale
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.outsmart247.scanner.AppContainer
import com.outsmart247.scanner.Routes
import com.outsmart247.scanner.data.local.ProductEntity
import com.outsmart247.scanner.domain.peso
import com.outsmart247.scanner.ui.home.SyncStatusBar
import com.outsmart247.scanner.ui.home.SyncViewModel
import com.outsmart247.scanner.ui.home.UpdateBanner
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

sealed interface ScanResult {
    val code: String
    data class Found(override val code: String, val products: List<ProductEntity>) : ScanResult
    data class NotFound(override val code: String) : ScanResult
}

class ScanViewModel(private val c: AppContainer) : ViewModel() {
    val result = MutableStateFlow<ScanResult?>(null)
    /** true = found, false = not found (for the beep) */
    val feedback = MutableSharedFlow<Boolean>(extraBufferCapacity = 4)

    fun onBarcode(code: String) {
        viewModelScope.launch {
            val matches = c.products.findByBarcode(code)
            result.value = if (matches.isEmpty()) ScanResult.NotFound(code) else ScanResult.Found(code, matches)
            feedback.emit(matches.isNotEmpty())
        }
    }

    /** Looks the last scan up again, e.g. after its barcode was just linked. */
    fun refresh() {
        val before = result.value ?: return
        viewModelScope.launch {
            val matches = c.products.findByBarcode(before.code)
            val now = if (matches.isEmpty()) ScanResult.NotFound(before.code) else ScanResult.Found(before.code, matches)
            result.compareAndSet(before, now)
        }
    }

    companion object {
        fun factory(c: AppContainer) = viewModelFactory { initializer { ScanViewModel(c) } }
    }
}

/** The app's start screen: live camera that price-checks whatever it sees. */
@Composable
fun ScanScreen(container: AppContainer, onNavigate: (String) -> Unit) {
    val vm: ScanViewModel = viewModel(factory = ScanViewModel.factory(container))
    val syncVm: SyncViewModel = viewModel(factory = SyncViewModel.factory(container))
    val result by vm.result.collectAsStateWithLifecycle()
    val sync by syncVm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    var torch by remember { mutableStateOf(false) }

    var hasCamera by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    val askCamera = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { hasCamera = it }
    LaunchedEffect(Unit) { if (!hasCamera) askCamera.launch(Manifest.permission.CAMERA) }

    val beeper = remember { ScanFeedback(context) }
    DisposableEffect(Unit) { onDispose { beeper.release() } }
    LaunchedEffect(Unit) { vm.feedback.collect { if (it) beeper.success() else beeper.notFound() } }
    LaunchedEffect(Unit) { vm.refresh() }
    LaunchedEffect(Unit) { syncVm.messages.collect { snackbar.showSnackbar(it) } }

    LaunchedEffect(Unit) { container.hardwareScanner.codes.collect { vm.onBarcode(it) } }

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Column(Modifier.fillMaxSize()) {
            // ---- camera ----
            Box(Modifier.fillMaxWidth().weight(1f).background(Color.Black)) {
                if (hasCamera) {
                    CameraScanner(onBarcode = vm::onBarcode, torchOn = torch, modifier = Modifier.fillMaxSize())
                    // aiming frame
                    Box(
                        Modifier.align(Alignment.Center).fillMaxWidth(0.8f).height(140.dp)
                            .border(BorderStroke(3.dp, Color.White.copy(alpha = 0.85f)), RoundedCornerShape(16.dp))
                    )
                    Text(
                        "Point at a barcode",
                        Modifier.align(Alignment.BottomCenter).padding(12.dp)
                            .background(Color.Black.copy(alpha = 0.5f), RoundedCornerShape(8.dp)).padding(horizontal = 10.dp, vertical = 4.dp),
                        color = Color.White, style = MaterialTheme.typography.labelLarge,
                    )
                } else {
                    Column(Modifier.align(Alignment.Center).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Camera permission is needed to scan barcodes.", color = Color.White)
                        Button(onClick = { askCamera.launch(Manifest.permission.CAMERA) }) { Text("Allow camera") }
                    }
                }
                // top overlay: torch, search, settings
                Row(
                    Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val colors = IconButtonDefaults.filledIconButtonColors(containerColor = Color.Black.copy(alpha = 0.45f), contentColor = Color.White)
                    if (hasCamera) FilledIconButton(onClick = { torch = !torch }, colors = colors) {
                        Icon(if (torch) Icons.Filled.FlashlightOff else Icons.Filled.FlashlightOn, contentDescription = "Flashlight")
                    }
                    FilledIconButton(onClick = { onNavigate(Routes.SEARCH) }, colors = colors) {
                        Icon(Icons.Filled.Search, contentDescription = "Search")
                    }
                    FilledIconButton(onClick = { onNavigate(Routes.SETTINGS) }, colors = colors) {
                        Icon(Icons.Filled.Settings, contentDescription = "Settings")
                    }
                }
            }

            // ---- result + status ----
            Column(
                Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                UpdateBanner(container.updater)
                SyncStatusBar(sync, onSync = { syncVm.sync() }, onSetup = { onNavigate(Routes.SETTINGS) }, onUploads = { onNavigate(Routes.UPLOADS) })
                when (val r = result) {
                    null -> Text(
                        "Scan a product to see its price.",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(8.dp),
                    )
                    is ScanResult.Found -> PriceCard(r) { container.cart.add(it); onNavigate(Routes.CHECKOUT) }
                    is ScanResult.NotFound -> NotFoundCard(r, onSearch = { onNavigate(Routes.SEARCH) }, onLink = { onNavigate(Routes.link(barcode = r.code)) })
                }
            }

            NavigationBar(Modifier.navigationBarsPadding()) {
                NavigationBarItem(selected = false, onClick = { onNavigate(Routes.CHECKOUT) }, icon = { Icon(Icons.Filled.PointOfSale, null) }, label = { Text("Checkout") })
                NavigationBarItem(selected = false, onClick = { onNavigate(Routes.link()) }, icon = { Icon(Icons.Filled.Link, null) }, label = { Text("Link") })
                NavigationBarItem(selected = false, onClick = { onNavigate(Routes.SEARCH) }, icon = { Icon(Icons.Filled.Search, null) }, label = { Text("Search") })
                NavigationBarItem(selected = false, onClick = { onNavigate(Routes.GCASH) }, icon = { Icon(Icons.Filled.AccountBalanceWallet, null) }, label = { Text("GCash") })
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = 96.dp))
    }
}

@Composable
private fun PriceCard(r: ScanResult.Found, onSell: (ProductEntity) -> Unit) {
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (r.products.size > 1) {
                Text("${r.products.size} products share this barcode", style = MaterialTheme.typography.labelLarge)
            }
            r.products.forEachIndexed { i, p ->
                if (i > 0) HorizontalDivider(Modifier.padding(vertical = 6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(p.product, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                        Text(
                            listOf(p.brand, p.size).filter { it.isNotBlank() }.joinToString(" · "),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Text(
                            p.category + (p.qty?.let { " · Qty ${it.toInt()}" } ?: ""),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(peso(p.price), fontSize = 34.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 12.dp))
                }
                OutlinedButton(onClick = { onSell(p) }) { Text("Add to sale") }
            }
            Text(r.code, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun NotFoundCard(r: ScanResult.NotFound, onSearch: () -> Unit, onLink: () -> Unit) {
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Not in the sheet", style = MaterialTheme.typography.titleMedium)
            Text("Barcode ${r.code} isn't linked to any product yet.", style = MaterialTheme.typography.bodyMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onLink) { Text("Link to a product") }
                OutlinedButton(onClick = onSearch) { Text("Search") }
            }
        }
    }
}
