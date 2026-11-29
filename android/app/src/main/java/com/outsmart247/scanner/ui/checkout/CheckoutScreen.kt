package com.outsmart247.scanner.ui.checkout

import com.outsmart247.scanner.ui.common.Segments
import com.outsmart247.scanner.ui.common.BottomBar
import com.outsmart247.scanner.ui.common.BigButton
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Add
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.background
import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.outsmart247.scanner.AppContainer
import com.outsmart247.scanner.Routes
import com.outsmart247.scanner.data.local.ProductEntity
import com.outsmart247.scanner.domain.Cart
import com.outsmart247.scanner.domain.CartLine
import com.outsmart247.scanner.domain.PaperSize
import com.outsmart247.scanner.domain.ServicePrices
import com.outsmart247.scanner.domain.ServiceType
import com.outsmart247.scanner.domain.money
import com.outsmart247.scanner.domain.parseMoney
import com.outsmart247.scanner.domain.peso
import com.outsmart247.scanner.domain.serviceLine
import com.outsmart247.scanner.ui.scan.CameraScanner
import com.outsmart247.scanner.ui.scan.ScanFeedback
import com.outsmart247.scanner.ui.search.ProductRow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch

private data class Receipt(val total: Double, val cash: Double?)

/** Ring up a sale: scan, search or add print/photocopy pages, then take payment. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CheckoutScreen(container: AppContainer, onNavigate: (String) -> Unit, onBack: () -> Unit) {
    val store = container.cart
    val cart by store.cart.collectAsStateWithLifecycle()
    val needsPrice by store.needsPrice.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var choices by remember { mutableStateOf<List<ProductEntity>>(emptyList()) }
    var editing by remember { mutableStateOf<CartLine?>(null) }
    var services by remember { mutableStateOf(false) }
    var paying by remember { mutableStateOf(false) }
    var clearing by remember { mutableStateOf(false) }
    var receipt by remember { mutableStateOf<Receipt?>(null) }

    var hasCamera by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { hasCamera = it }
    val beeper = remember { ScanFeedback(context) }
    DisposableEffect(Unit) { onDispose { beeper.release() } }

    // Don't add items behind an open dialog (e.g. while the customer is paying).
    val dialogOpen = choices.isNotEmpty() || editing != null || services || paying || clearing || receipt != null || needsPrice != null
    val scans = remember { MutableSharedFlow<String>(extraBufferCapacity = 8) }
    LaunchedEffect(dialogOpen) {
        if (dialogOpen) return@LaunchedEffect
        merge(scans, container.hardwareScanner.codes).collect { code ->
            val found = container.products.findByBarcode(code)
            when (found.size) {
                0 -> {
                    beeper.notFound()
                    scope.launch {
                        snackbar.currentSnackbarData?.dismiss()
                        val r = snackbar.showSnackbar("$code isn't in the sheet", actionLabel = "Link", withDismissAction = true, duration = SnackbarDuration.Long)
                        if (r == SnackbarResult.ActionPerformed) onNavigate(Routes.link(barcode = code))
                    }
                }
                1 -> { store.add(found[0]); beeper.success() }
                else -> { choices = found; beeper.success() }
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Checkout") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                },
                actions = { if (cart.lines.isNotEmpty()) TextButton(onClick = { clearing = true }) { Text("Clear") } },
            )
        },
        snackbarHost = { SnackbarHost(snackbar, Modifier.padding(bottom = 96.dp)) },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(top = padding.calculateTopPadding())) {
            Box(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(150.dp).clip(MaterialTheme.shapes.large)
                    .background(Color.Black),
                contentAlignment = Alignment.Center,
            ) {
                if (hasCamera) CameraScanner(onBarcode = { scans.tryEmit(it) }, modifier = Modifier.fillMaxSize())
                else Button(onClick = { ask.launch(Manifest.permission.CAMERA) }) { Text("Allow camera") }
            }
            Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                val m = Modifier.weight(1f).heightIn(min = 48.dp)
                FilledTonalButton(onClick = { onNavigate(Routes.PICK) }, modifier = m, shape = MaterialTheme.shapes.medium) { Text("Search") }
                FilledTonalButton(onClick = { services = true }, modifier = m, shape = MaterialTheme.shapes.medium) { Text("Print / copy") }
            }
            LazyColumn(Modifier.fillMaxWidth().weight(1f)) {
                if (cart.lines.isEmpty()) item {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("No items yet", style = MaterialTheme.typography.headlineSmall)
                        Text("Scan a product, search for it, or add print pages.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                items(cart.lines) { line ->
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(line.product, style = MaterialTheme.typography.titleSmall)
                            Text(
                                listOf(line.size.ifBlank { line.brand }, "${peso(line.price)} each").filter { it.isNotBlank() }.joinToString(", "),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Row(
                            Modifier.padding(start = 8.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            IconButton(onClick = { store.setQty(line, line.qty - 1) }) {
                                Icon(Icons.Filled.Remove, contentDescription = "One less ${line.product}")
                            }
                            Text(
                                "${line.qty}",
                                Modifier.clickable(onClickLabel = "Change quantity") { editing = line }.widthIn(min = 28.dp).padding(vertical = 12.dp),
                                style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center,
                            )
                            IconButton(onClick = { store.setQty(line, line.qty + 1) }) {
                                Icon(Icons.Filled.Add, contentDescription = "One more ${line.product}")
                            }
                        }
                        Text(
                            peso(line.total), Modifier.widthIn(min = 76.dp).padding(start = 8.dp),
                            style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.End,
                        )
                    }
                    HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
                }
            }
            BottomBar {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        val n = cart.lines.sumOf { it.qty }
                        Text(if (n == 1) "1 item" else "$n items", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(peso(cart.total), style = MaterialTheme.typography.displaySmall, maxLines = 1)
                    }
                    BigButton("Take payment", onClick = { paying = true }, enabled = cart.lines.isNotEmpty())
                }
            }
        }
    }

    if (choices.isNotEmpty()) AlertDialog(
        onDismissRequest = { choices = emptyList() },
        title = { Text("Which product?") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                choices.forEach { p -> ProductRow(p, Modifier.clickable { choices = emptyList(); store.add(p) }) }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = { choices = emptyList() }) { Text("Cancel") } },
    )
    needsPrice?.let { p ->
        NumberDialog("No price in the sheet", "${p.product} ${p.size}".trim(), "Price", "", decimal = true, "Add",
            onDismiss = { store.needsPrice.value = null }) { v -> store.needsPrice.value = null; store.add(p, v) }
    }
    editing?.let { line ->
        NumberDialog("Quantity", line.product, "Quantity (0 removes it)", "${line.qty}", decimal = false, "Set",
            onDismiss = { editing = null }) { v -> editing = null; store.setQty(line, v.toInt()) }
    }
    if (services) ServiceDialog(onDismiss = { services = false }) { services = false; store.add(it) }
    if (clearing) AlertDialog(
        onDismissRequest = { clearing = false },
        title = { Text("Clear this sale?") },
        text = { Text("All items will be removed. Nothing is recorded.") },
        confirmButton = { Button(onClick = { clearing = false; store.clear() }) { Text("Clear") } },
        dismissButton = { TextButton(onClick = { clearing = false }) { Text("Keep") } },
    )
    if (paying) PayDialog(cart, onDismiss = { paying = false }) { cash ->
        scope.launch {
            val error = runCatching { store.complete(cash)?.let { receipt = Receipt(it.total, cash) } }.exceptionOrNull()
            paying = false
            if (error != null) snackbar.showSnackbar("Sale not saved: ${error.message}")
        }
    }
    receipt?.let { r ->
        AlertDialog(
            onDismissRequest = { receipt = null },
            title = { Text("Sale saved") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Total ${peso(r.total)}")
                    r.cash?.let {
                        Text("Cash ${peso(it)}")
                        Text("Change ${peso(money(it - r.total))}", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                    }
                    Text("It uploads to your sheet automatically.", style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = { Button(onClick = { receipt = null }) { Text("Next customer") } },
        )
    }
}

@Composable
private fun NumberDialog(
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

@Composable
private fun PayDialog(cart: Cart, onDismiss: () -> Unit, onPay: (Double?) -> Unit) {
    var text by remember { mutableStateOf("") }
    var sent by remember { mutableStateOf(false) }
    val cash = parseMoney(text)
    val valid = text.isBlank() || (cash != null && cash >= cart.total)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Total ${peso(cart.total)}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = text, onValueChange = { text = it }, singleLine = true, isError = !valid,
                    label = { Text("Cash received (optional)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = { text = plain(cart.total) }) { Text("Exact") }
                    listOf(100, 500, 1000).filter { it > cart.total }.forEach { n -> TextButton(onClick = { text = "$n" }) { Text("₱$n") } }
                }
                Text(
                    when {
                        text.isBlank() -> "Leave blank to record the sale without cash and change."
                        cash == null -> "Enter a valid amount."
                        !valid -> "Short by ${peso(money(cart.total - cash))}"
                        else -> "Change ${peso(money(cash - cart.total))}"
                    },
                    style = if (valid && cash != null) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.bodyMedium,
                )
            }
        },
        confirmButton = { Button(onClick = { sent = true; onPay(cash) }, enabled = valid && !sent) { Text("Save sale") } },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !sent) { Text("Cancel") } },
    )
}

private fun plain(v: Double) = if (v == Math.rint(v)) v.toLong().toString() else "%.2f".format(java.util.Locale.ROOT, v)

@Composable
private fun ServiceDialog(onDismiss: () -> Unit, onAdd: (CartLine) -> Unit) {
    var type by remember { mutableStateOf(ServiceType.PRINT_BW) }
    var size by remember { mutableStateOf(PaperSize.SHORT) }
    var pagesText by remember { mutableStateOf("1") }
    val pages = pagesText.toIntOrNull()?.takeIf { it in 1..Cart.MAX_QTY }
    val copying = type == ServiceType.PHOTOCOPY_BW || type == ServiceType.PHOTOCOPY_COLOR
    val color = type == ServiceType.PRINT_COLOR || type == ServiceType.PHOTOCOPY_COLOR
    fun service(copy: Boolean, inColor: Boolean) = when {
        copy -> if (inColor) ServiceType.PHOTOCOPY_COLOR else ServiceType.PHOTOCOPY_BW
        else -> if (inColor) ServiceType.PRINT_COLOR else ServiceType.PRINT_BW
    }
    val price = ServicePrices().perPage(type, size)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Print / photocopy") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Segments(listOf(false, true), copying, { if (it) "Photocopy" else "Print" }, { type = service(it, color) })
                Segments(listOf(false, true), color, { if (it) "Color" else "B&W" }, { type = service(copying, it) }, Modifier.padding(top = 8.dp))
                Segments(PaperSize.entries, size, { it.label }, { size = it }, Modifier.padding(vertical = 8.dp))
                OutlinedTextField(
                    value = pagesText, onValueChange = { pagesText = it }, label = { Text("Pages") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
                Text(peso(price * (pages ?: 0)), Modifier.padding(top = 12.dp), style = MaterialTheme.typography.displaySmall)
                Text("${peso(price)} per page", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = {
            Button(
                onClick = { pages?.let { n -> serviceLine(type, size).let { onAdd(CartLine(it.product, it.brand, it.size, price, n)) } } },
                enabled = pages != null,
            ) { Text("Add") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
