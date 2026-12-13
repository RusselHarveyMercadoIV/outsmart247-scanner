package com.outsmart247.scanner.ui.scan

import com.outsmart247.scanner.ui.common.LocalFeedback
import com.outsmart247.scanner.ui.common.Cue
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.outlined.ShoppingCart
import androidx.compose.material.icons.outlined.Print
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.TextButton
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import com.outsmart247.scanner.ui.common.BigAmount
import com.outsmart247.scanner.ui.common.CircleButton
import com.outsmart247.scanner.ui.common.ScanFrame
import com.outsmart247.scanner.ui.common.SheetShape
import com.outsmart247.scanner.ui.common.detail
import com.outsmart247.scanner.ui.theme.Charcoal
import com.outsmart247.scanner.ui.theme.CharcoalSoft
import com.outsmart247.scanner.ui.theme.Green
import com.outsmart247.scanner.ui.theme.GreenBright
import com.outsmart247.scanner.ui.theme.Ink
import com.outsmart247.scanner.ui.theme.Mist
import com.outsmart247.scanner.ui.theme.Red
import com.outsmart247.scanner.ui.theme.RedDeep
import com.outsmart247.scanner.ui.theme.Slate
import com.outsmart247.scanner.ui.theme.Yellow
import com.outsmart247.scanner.ui.common.BigButton
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.material3.Surface
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Spacer
import androidx.compose.animation.animateContentSize
import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

sealed interface ScanResult {
    val code: String
    data class Found(override val code: String, val products: List<ProductEntity>) : ScanResult
    data class NotFound(override val code: String) : ScanResult
}

class ScanViewModel(private val c: AppContainer) : ViewModel() {
    val result = MutableStateFlow<ScanResult?>(null)

    fun onBarcode(code: String) {
        viewModelScope.launch {
            val matches = c.products.findByBarcode(code)
            result.value = if (matches.isEmpty()) ScanResult.NotFound(code) else ScanResult.Found(code, matches)
            c.feedback.play(if (matches.size == 1) Cue.SCAN else Cue.UNKNOWN)
        }
    }

    fun clear() {
        result.value = null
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

    LaunchedEffect(Unit) { vm.refresh() }
    LaunchedEffect(Unit) { syncVm.messages.collect { snackbar.showSnackbar(it) } }

    LaunchedEffect(Unit) { container.hardwareScanner.codes.collect { vm.onBarcode(it) } }

    val cart by container.cart.cart.collectAsStateWithLifecycle()

    val r = result
    BackHandler(enabled = r != null) { vm.clear() }

    Box(Modifier.fillMaxSize().background(Charcoal)) {
        Column(Modifier.fillMaxSize()) {
            // ---- camera ----
            Box(Modifier.fillMaxWidth().weight(1f).clipToBounds()) {
                if (hasCamera) {
                    val area = remember { ScanArea() }
                    CameraScanner(onBarcode = vm::onBarcode, area = area, torchOn = torch, modifier = Modifier.fillMaxSize())
                    Column(
                        Modifier.fillMaxSize().statusBarsPadding().padding(top = 56.dp),
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
                    ) {
                        ScanFrame(if (r is ScanResult.Found) GreenBright else Yellow, Modifier.fillMaxWidth(0.74f).weight(1f, fill = false).height(170.dp).scanArea(area))
                        if (r == null) Text(
                            "Scan to check a price", Modifier.padding(top = 14.dp, bottom = 10.dp).clip(CircleShape)
                                .background(Charcoal.copy(alpha = 0.6f)).padding(horizontal = 14.dp, vertical = 6.dp),
                            style = MaterialTheme.typography.titleSmall, color = Color.White,
                        )
                    }
                } else {
                    Column(
                        Modifier.align(Alignment.Center).padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text("Allow the camera to scan barcodes", color = Color.White, style = MaterialTheme.typography.titleSmall)
                        Button(onClick = { askCamera.launch(Manifest.permission.CAMERA) }) { Text("Allow camera") }
                    }
                }
                Row(
                    Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    SyncPill(sync, onClick = { if (sync.configured) syncVm.sync() else onNavigate(Routes.SETTINGS) })
                    Spacer(Modifier.weight(1f))
                    if (hasCamera) CircleButton(
                        if (torch) Icons.Filled.FlashOff else Icons.Filled.FlashOn,
                        if (torch) "Turn flashlight off" else "Turn flashlight on",
                        { torch = !torch }, color = CharcoalSoft, content = Color.White,
                    )
                    CircleButton(Icons.Filled.Tune, "Settings", { onNavigate(Routes.SETTINGS) }, color = CharcoalSoft, content = Color.White)
                }
            }

            // ---- panel ----
            Column(
                Modifier.fillMaxWidth().heightIn(max = (LocalConfiguration.current.screenHeightDp * 0.66f).dp)
                    .clip(SheetShape).background(Color.White).verticalScroll(rememberScrollState())
                    .navigationBarsPadding().padding(20.dp).animateContentSize(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                UpdateBanner(container.updater)
                SyncNotice(sync, onUploads = { onNavigate(Routes.UPLOADS) })
                when (r) {
                    null -> HomeActions(if (cart.lines.isEmpty()) "New sale" else "Sale ${peso(cart.total)}", onNavigate)
                    is ScanResult.Found -> {
                        if (r.products.size > 1) Text("${r.products.size} products use this barcode", style = MaterialTheme.typography.titleSmall)
                        r.products.forEachIndexed { i, p ->
                            if (i > 0) HorizontalDivider()
                            Price(p, onClose = if (i == 0) vm::clear else null) {
                                vm.clear()
                                if (p.price != null) container.feedback.play(Cue.MORE)
                                container.cart.add(p)
                                onNavigate(Routes.CHECKOUT)
                            }
                        }
                    }
                    is ScanResult.NotFound -> NewBarcode(r, onClose = vm::clear, onLink = { onNavigate(Routes.link(barcode = r.code)) })
                }
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(16.dp))
    }
}

@Composable
private fun HomeActions(sale: String, onNavigate: (String) -> Unit) {
    val cue = LocalFeedback.current
    Surface(onClick = { onNavigate(Routes.SEARCH) }, color = Mist, contentColor = Slate, shape = CircleShape) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(Icons.Filled.Search, contentDescription = null, tint = Ink)
            Text("Search products", style = MaterialTheme.typography.bodyLarge)
        }
    }
    Surface(onClick = { cue(Cue.CLICK); onNavigate(Routes.CHECKOUT) }, color = Red, contentColor = Color.White, shape = MaterialTheme.shapes.large) {
        Row(Modifier.fillMaxWidth().heightIn(min = 80.dp).padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(sale, Modifier.weight(1f), style = MaterialTheme.typography.headlineMedium)
            Icon(Icons.Outlined.ShoppingCart, contentDescription = null, modifier = Modifier.size(34.dp))
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val gap = 12.dp
        // Reserve space for the widest service name, including scaled text and side padding.
        val tileWidth = (maxWidth - gap * 2) / 3
        val stacked = tileWidth < 12.dp + 64.dp * LocalDensity.current.fontScale
        if (stacked) {
            Column(verticalArrangement = Arrangement.spacedBy(gap)) {
                ServiceActions(Modifier.fillMaxWidth(), stacked = true, onNavigate = onNavigate)
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                ServiceActions(Modifier.weight(1f), stacked = false, onNavigate = onNavigate)
            }
        }
    }
}

@Composable
private fun ServiceActions(modifier: Modifier, stacked: Boolean, onNavigate: (String) -> Unit) {
    ServiceButton("GCash", Icons.Filled.SwapHoriz, Green, Color.White, modifier, stacked) { onNavigate(Routes.GCASH) }
    ServiceButton("Print", Icons.Outlined.Print, Yellow, Ink, modifier, stacked) { onNavigate(Routes.PRINT) }
    ServiceButton("Load", Icons.Filled.PhoneAndroid, Ink, Color.White, modifier, stacked) { onNavigate(Routes.LOAD) }
}

@Composable
private fun ServiceButton(
    label: String, icon: ImageVector, color: Color, content: Color,
    modifier: Modifier, stacked: Boolean, onClick: () -> Unit,
) {
    val cue = LocalFeedback.current
    Surface(
        onClick = { cue(Cue.CLICK); onClick() }, modifier = modifier,
        color = color, contentColor = content, shape = MaterialTheme.shapes.medium,
    ) {
        if (stacked) {
            Row(
                Modifier.heightIn(min = 60.dp).padding(horizontal = 20.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(icon, contentDescription = null)
                Text(label, style = MaterialTheme.typography.labelLarge)
            }
        } else {
            Column(
                Modifier.heightIn(min = 92.dp).padding(horizontal = 6.dp, vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
            ) {
                Icon(icon, contentDescription = null, modifier = Modifier.size(28.dp))
                Text(label, style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

@Composable
private fun Price(p: ProductEntity, onClose: (() -> Unit)?, onSell: () -> Unit) {
    Row {
        Column(Modifier.weight(1f)) {
            Text(p.product, style = MaterialTheme.typography.headlineSmall)
            if (p.detail().isNotBlank()) Text(p.detail(), color = Slate)
        }
        onClose?.let { CircleButton(Icons.Filled.Close, "Close", it) }
    }
    if (p.price == null) Text("No price in the sheet", style = MaterialTheme.typography.headlineLarge) else BigAmount(peso(p.price))
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        p.qty?.let { Text("${it.toInt()} in stock", style = MaterialTheme.typography.labelLarge, color = if (it > 0) Green else RedDeep) }
        Text(p.category, color = Slate)
    }
    BigButton("Add to sale", onSell, Modifier.fillMaxWidth())
}

@Composable
private fun NewBarcode(r: ScanResult.NotFound, onClose: () -> Unit, onLink: () -> Unit) {
    Box(Modifier.size(64.dp).clip(MaterialTheme.shapes.medium).background(Yellow), contentAlignment = Alignment.Center) {
        Icon(Icons.Filled.Link, contentDescription = null, tint = Ink, modifier = Modifier.size(32.dp))
    }
    Text("New barcode", style = MaterialTheme.typography.headlineLarge)
    Text(
        "${r.code} isn't linked to a product. Link it once and it will scan from then on.",
        style = MaterialTheme.typography.bodyLarge, color = Slate,
    )
    BigButton("Link to a product", onLink, Modifier.fillMaxWidth())
    TextButton(onClick = onClose, modifier = Modifier.fillMaxWidth()) { Text("Not now", color = Ink) }
}
