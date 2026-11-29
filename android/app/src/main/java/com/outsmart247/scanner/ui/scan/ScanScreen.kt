package com.outsmart247.scanner.ui.scan

import com.outsmart247.scanner.ui.theme.TagYellow
import com.outsmart247.scanner.ui.common.PriceTag
import com.outsmart247.scanner.ui.common.BigButton
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.material3.Surface
import androidx.compose.material3.FilledTonalButton
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Spacer
import androidx.compose.animation.animateContentSize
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
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.unit.dp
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
import com.outsmart247.scanner.ui.home.SyncNotice
import com.outsmart247.scanner.ui.home.SyncPill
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

    val cart by container.cart.cart.collectAsStateWithLifecycle()

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Column(Modifier.fillMaxSize()) {
            // ---- camera ----
            Box(Modifier.fillMaxWidth().weight(1f).background(Color.Black).clipToBounds()) {
                if (hasCamera) {
                    CameraScanner(onBarcode = vm::onBarcode, torchOn = torch, modifier = Modifier.fillMaxSize())
                    Box(
                        Modifier.align(Alignment.Center).fillMaxWidth(0.72f).height(120.dp)
                            .border(BorderStroke(3.dp, TagYellow), RoundedCornerShape(12.dp))
                    )
                } else {
                    Column(
                        Modifier.align(Alignment.Center).padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text("Allow the camera to scan barcodes", color = Color.White, style = MaterialTheme.typography.titleMedium)
                        Button(onClick = { askCamera.launch(Manifest.permission.CAMERA) }) { Text("Allow camera") }
                    }
                }
                Row(
                    Modifier.fillMaxWidth().statusBarsPadding().padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    SyncPill(sync, onClick = { if (sync.configured) syncVm.sync() else onNavigate(Routes.SETTINGS) })
                    Spacer(Modifier.weight(1f))
                    val colors = IconButtonDefaults.filledIconButtonColors(containerColor = Color.Black.copy(alpha = 0.5f), contentColor = Color.White)
                    if (hasCamera) FilledIconButton(onClick = { torch = !torch }, colors = colors) {
                        Icon(
                            if (torch) Icons.Filled.FlashlightOff else Icons.Filled.FlashlightOn,
                            contentDescription = if (torch) "Turn flashlight off" else "Turn flashlight on",
                        )
                    }
                    FilledIconButton(onClick = { onNavigate(Routes.SETTINGS) }, colors = colors) {
                        Icon(Icons.Filled.Settings, contentDescription = "Settings")
                    }
                }
            }

            // ---- result ----
            Column(
                Modifier.fillMaxWidth().heightIn(max = 360.dp).verticalScroll(rememberScrollState())
                    .animateContentSize().padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                UpdateBanner(container.updater)
                SyncNotice(sync, onUploads = { onNavigate(Routes.UPLOADS) })
                when (val r = result) {
                    null -> {
                        Text("Scan to check a price", style = MaterialTheme.typography.headlineSmall)
                        Text("Line up the barcode inside the yellow frame.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    is ScanResult.Found -> {
                        if (r.products.size > 1) Text("${r.products.size} products use this barcode", style = MaterialTheme.typography.titleMedium)
                        r.products.forEach { p ->
                            PriceTag(p)
                            FilledTonalButton(
                                onClick = { container.cart.add(p); onNavigate(Routes.CHECKOUT) },
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                                shape = MaterialTheme.shapes.medium,
                            ) { Text("Add to sale") }
                        }
                    }
                    is ScanResult.NotFound -> NotFound(r, onLink = { onNavigate(Routes.link(barcode = r.code)) })
                }
            }

            // ---- actions ----
            Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)) {
                Row(
                    Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SideAction(Icons.Filled.Search, "Search") { onNavigate(Routes.SEARCH) }
                    BigButton(
                        if (cart.lines.isEmpty()) "Checkout" else "Sale ${peso(cart.total)}",
                        onClick = { onNavigate(Routes.CHECKOUT) },
                        modifier = Modifier.weight(1f),
                    )
                    SideAction(Icons.Filled.AccountBalanceWallet, "GCash") { onNavigate(Routes.GCASH) }
                }
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = 120.dp))
    }
}

@Composable
private fun SideAction(icon: ImageVector, label: String, onClick: () -> Unit) {
    Surface(onClick = onClick, color = Color.Transparent, shape = MaterialTheme.shapes.medium) {
        Column(
            Modifier.widthIn(min = 68.dp).heightIn(min = 60.dp).padding(6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Text(label, style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
private fun NotFound(r: ScanResult.NotFound, onLink: () -> Unit) {
    Text("Not linked to a product yet", style = MaterialTheme.typography.headlineSmall)
    Text("Barcode ${r.code}. Choose its product once and it will scan from then on.", color = MaterialTheme.colorScheme.onSurfaceVariant)
    Button(onClick = onLink, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp), shape = MaterialTheme.shapes.medium) {
        Text("Link to a product")
    }
}
