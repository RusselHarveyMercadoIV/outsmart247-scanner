package com.outsmart247.scanner.ui.checkout

import com.outsmart247.scanner.ui.common.Cue
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Surface
import androidx.compose.ui.draw.clipToBounds
import com.outsmart247.scanner.ui.common.BackButton
import com.outsmart247.scanner.domain.Terminal
import com.outsmart247.scanner.ui.common.Choices
import com.outsmart247.scanner.ui.common.CircleButton
import com.outsmart247.scanner.ui.common.ScanFrame
import com.outsmart247.scanner.ui.common.SheetShape
import com.outsmart247.scanner.ui.common.Stepper
import com.outsmart247.scanner.ui.theme.Charcoal
import com.outsmart247.scanner.ui.theme.CharcoalSoft
import com.outsmart247.scanner.ui.theme.Green
import com.outsmart247.scanner.ui.theme.Ink
import com.outsmart247.scanner.ui.theme.Mist
import com.outsmart247.scanner.ui.theme.Red
import com.outsmart247.scanner.ui.theme.Slate
import com.outsmart247.scanner.ui.theme.Yellow
import com.outsmart247.scanner.ui.theme.YellowSoft
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.material.icons.filled.Add
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.background
import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.outsmart247.scanner.AppContainer
import com.outsmart247.scanner.Routes
import com.outsmart247.scanner.data.local.ProductEntity
import com.outsmart247.scanner.domain.Cart
import com.outsmart247.scanner.domain.CartLine
import com.outsmart247.scanner.domain.parseMoney
import com.outsmart247.scanner.domain.peso
import com.outsmart247.scanner.ui.scan.CameraScanner
import com.outsmart247.scanner.ui.search.ProductRow
import com.outsmart247.scanner.ui.scan.ScanArea
import com.outsmart247.scanner.ui.scan.scanArea
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch

/** Ring up a sale: scan, search or add print/photocopy pages, then take payment. */
@Composable
fun CheckoutScreen(container: AppContainer, onNavigate: (String) -> Unit, onBack: () -> Unit) {
    val store = container.cart
    val cue = container.feedback::play
    val cart by store.cart.collectAsStateWithLifecycle()
    val held by store.held.collectAsStateWithLifecycle()
    val shortScreen = LocalConfiguration.current.screenHeightDp < 720
    val terminal by store.terminal.collectAsStateWithLifecycle()
    val needsPrice by store.needsPrice.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var choices by remember { mutableStateOf<List<ProductEntity>>(emptyList()) }
    var editing by remember { mutableStateOf<CartLine?>(null) }
    var clearing by remember { mutableStateOf(false) }

    var hasCamera by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { hasCamera = it }

    // Don't add items behind an open dialog.
    val dialogOpen = choices.isNotEmpty() || editing != null || clearing || needsPrice != null
    val scans = remember { MutableSharedFlow<String>(extraBufferCapacity = 8) }
    LaunchedEffect(dialogOpen) {
        if (dialogOpen) return@LaunchedEffect
        merge(scans, container.hardwareScanner.codes).collect { code ->
            val found = container.products.findByBarcode(code)
            when (found.size) {
                0 -> {
                    cue(Cue.UNKNOWN)
                    scope.launch {
                        snackbar.currentSnackbarData?.dismiss()
                        val r = snackbar.showSnackbar("$code isn't in the sheet", actionLabel = "Link", withDismissAction = true, duration = SnackbarDuration.Long)
                        if (r == SnackbarResult.ActionPerformed) onNavigate(Routes.link(barcode = code))
                    }
                }
                1 -> { store.add(found[0]); cue(Cue.SCAN) }
                else -> { choices = found; cue(Cue.UNKNOWN) }
            }
        }
    }

    Box(Modifier.fillMaxSize().background(Charcoal)) {
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxWidth().height(if (shortScreen) 140.dp else 176.dp).clipToBounds(), contentAlignment = Alignment.Center) {
                if (hasCamera) {
                    val area = remember { ScanArea() }
                    CameraScanner(onBarcode = { scans.tryEmit(it) }, area = area, modifier = Modifier.fillMaxSize())
                    ScanFrame(Yellow, Modifier.statusBarsPadding().padding(top = 12.dp).fillMaxWidth(0.55f).height(84.dp).scanArea(area))
                } else Button(onClick = { ask.launch(Manifest.permission.CAMERA) }) { Text("Allow camera") }
                Box(Modifier.align(Alignment.TopStart).statusBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp)) {
                    BackButton(onBack, color = CharcoalSoft, content = Color.White)
                }
                if (held.isNotEmpty()) Surface(
                    onClick = { onNavigate(Routes.HELD) }, color = Yellow, contentColor = Ink, shape = CircleShape,
                    modifier = Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    Box(Modifier.heightIn(min = 48.dp).padding(horizontal = 18.dp), contentAlignment = Alignment.Center) {
                        Text("Saved ${held.size}", style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
            Column(
                Modifier.fillMaxWidth().weight(1f).clip(SheetShape).background(Color.White).navigationBarsPadding()
                    .padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("New sale", Modifier.weight(1f), style = MaterialTheme.typography.headlineMedium)
                    if (cart.lines.isNotEmpty()) CircleButton(Icons.Outlined.Delete, "Clear sale", { clearing = true })
                    CircleButton(Icons.Filled.Search, "Search products", { onNavigate(Routes.PICK) })
                    Surface(onClick = { onNavigate(Routes.PRINT) }, color = Yellow, contentColor = Ink, shape = CircleShape) {
                        Box(Modifier.heightIn(min = 48.dp).padding(horizontal = 18.dp), contentAlignment = Alignment.Center) {
                            Text("Print", style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
                LazyColumn(Modifier.fillMaxWidth().weight(1f)) {
                    if (cart.lines.isEmpty()) item {
                        Text("Scan a product, search for it, or add print pages.", Modifier.padding(vertical = 12.dp), style = MaterialTheme.typography.bodyLarge, color = Slate)
                    }
                    items(cart.lines) { line ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f).padding(end = 8.dp)) {
                                Text(line.product, style = MaterialTheme.typography.titleSmall)
                                Text(
                                    listOf(line.size.ifBlank { line.brand }, "${peso(line.price)} each").filter { it.isNotBlank() }.joinToString(", "),
                                    style = MaterialTheme.typography.bodySmall, color = Slate,
                                )
                            }
                            Stepper(line.qty, line.product, { store.setQty(line, it) }, onTapNumber = { editing = line })
                            Text(
                                peso(line.total), Modifier.widthIn(min = 64.dp).padding(start = 8.dp),
                                style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.End,
                            )
                        }
                    }
                }
                val ready = cart.lines.isNotEmpty()
                if (ready) Surface(
                    onClick = { cue(Cue.CLICK); onNavigate(Routes.HOLD) }, modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.medium, color = YellowSoft, contentColor = Ink,
                ) {
                    Box(Modifier.heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
                        Text("Save for later", style = MaterialTheme.typography.labelLarge)
                    }
                }
                if (ready) Choices(listOf(false, true), terminal, { if (it) "Terminal" else "Cash" }, { store.terminal.value = it })
                val fee = Terminal.fee(cart.total)
                if (ready && terminal) Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Convenience fee, 3%", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, color = Slate)
                    Text(peso(fee), style = MaterialTheme.typography.titleMedium)
                }
                val canPay = ready && (!terminal || cart.total > 0)
                Surface(
                    onClick = { cue(Cue.CLICK); onNavigate(if (terminal) Routes.INVOICE else Routes.PAY) }, enabled = canPay, shape = MaterialTheme.shapes.extraLarge,
                    color = if (!canPay) Mist else if (terminal) Green else Red, contentColor = if (canPay) Color.White else Slate,
                ) {
                    Row(Modifier.fillMaxWidth().heightIn(min = 84.dp).padding(horizontal = 24.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(if (terminal) "Show invoice" else "Take payment", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                        Text(peso(if (terminal) Terminal.charged(cart.total) else cart.total), style = MaterialTheme.typography.displaySmall, maxLines = 1)
                    }
                }
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 108.dp))
    }

    if (choices.isNotEmpty()) AlertDialog(
        onDismissRequest = { choices = emptyList() },
        title = { Text("Which product?") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                choices.forEach { p -> ProductRow(p, onClick = { choices = emptyList(); store.add(p); if (p.price != null) cue(Cue.MORE) }) }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = { choices = emptyList() }) { Text("Cancel") } },
    )
    needsPrice?.let { p ->
        NumberDialog("No price in the sheet", "${p.product} ${p.size}".trim(), "Price", "", decimal = true, "Add",
            onDismiss = { store.needsPrice.value = null }) { v -> store.needsPrice.value = null; store.add(p, v); cue(Cue.MORE) }
    }
    editing?.let { line ->
        NumberDialog("Quantity", line.product, "Quantity (0 removes it)", "${line.qty}", decimal = false, "Set",
            onDismiss = { editing = null }) { v -> 
                val to = v.toInt()
                editing = null
                if (to != line.qty) cue(if (to > line.qty) Cue.MORE else if (to == 0) Cue.REMOVED else Cue.LESS)
                store.setQty(line, to)
            }
    }
    if (clearing) AlertDialog(
        onDismissRequest = { clearing = false },
        title = { Text("Clear this sale?") },
        text = { Text("All items will be removed. Nothing is recorded.") },
        confirmButton = { Button(onClick = { clearing = false; store.clear(); cue(Cue.REMOVED) }) { Text("Clear") } },
        dismissButton = { TextButton(onClick = { clearing = false }) { Text("Keep") } },
    )
}

@Composable
internal fun NumberDialog(
    title: String, subtitle: String, label: String, initial: String, decimal: Boolean, action: String,
    onDismiss: () -> Unit, onValue: (Double) -> Unit,
) {
    var text by remember { mutableStateOf(initial) }
    val value = if (decimal) parseMoney(text) else text.toIntOrNull()?.takeIf { it in 0..Cart.MAX_QTY }?.toDouble()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(subtitle)
                OutlinedTextField(
                    value = text, onValueChange = { text = it }, label = { Text(label) }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = if (decimal) KeyboardType.Decimal else KeyboardType.Number),
                )
            }
        },
        confirmButton = { Button(onClick = { value?.let(onValue) }, enabled = value != null) { Text(action) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
