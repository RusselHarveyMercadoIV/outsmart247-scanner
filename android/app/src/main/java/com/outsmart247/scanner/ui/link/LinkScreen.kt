package com.outsmart247.scanner.ui.link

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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import com.outsmart247.scanner.data.local.ProductEntity
import com.outsmart247.scanner.data.remote.ApiException
import com.outsmart247.scanner.domain.linkableBarcode
import com.outsmart247.scanner.domain.peso
import com.outsmart247.scanner.ui.scan.CameraScanner
import com.outsmart247.scanner.ui.search.ProductRow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class LinkState(
    val barcode: String? = null,
    /** chosen product; with a barcode set, the confirmation dialog is shown */
    val product: ProductEntity? = null,
    /** products that already have this barcode */
    val linkedTo: List<ProductEntity> = emptyList(),
    val busy: Boolean = false,
    val error: String? = null,
    val done: String? = null,
)

private fun ProductEntity.label() = listOf(product, brand, size).filter { it.isNotBlank() }.joinToString(" · ")
private fun ProductEntity.identity() = listOf(category, product, brand, size)

@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
class LinkViewModel(private val c: AppContainer, barcode: String?, productId: String?) : ViewModel() {
    val state = MutableStateFlow(LinkState())
    val query = MutableStateFlow("")
    val results = query.debounce(150).flatMapLatest { c.products.search(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    init {
        viewModelScope.launch {
            if (productId != null) {
                val p = c.products.byId(productId)
                state.update { it.copy(product = p) }
            }
            if (barcode != null) setBarcode(barcode)
        }
    }

    fun setBarcode(raw: String) {
        val s = state.value
        if (s.barcode != null || s.done != null) return // already holding one; ignore further camera reads
        val code = linkableBarcode(raw)
        if (code == null) {
            state.update { it.copy(error = "That isn't a product barcode.") }
            return
        }
        viewModelScope.launch {
            val linked = c.products.findByBarcode(code)
            state.update { if (it.barcode != null) it else it.copy(barcode = code, linkedTo = linked, error = null) }
        }
    }

    fun pick(p: ProductEntity) = state.update { it.copy(product = p, error = null) }

    fun cancelPick() = state.update { if (it.busy) it else it.copy(product = null, error = null) }

    fun rescan() = state.update { if (it.busy) it else it.copy(barcode = null, linkedTo = emptyList(), error = null) }

    fun next() {
        query.value = ""
        state.value = LinkState()
    }

    /** Called from the dialog, so every product in [LinkState.linkedTo] has been shown as a warning. */
    fun confirm() {
        val s = state.value
        val p = s.product ?: return
        val code = s.barcode ?: return
        if (s.busy) return
        state.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            try {
                val res = try {
                    c.products.linkBarcode(p, code)
                } catch (e: ApiException) {
                    if (e.code != "BARCODE_IN_USE") throw e
                    val conflicts = c.products.conflictsIn(e)
                    val shown = s.linkedTo.map { it.identity() }.toSet()
                    if (conflicts.isEmpty() || conflicts.any { it.identity() !in shown }) {
                        // The sheet knows about products this phone hasn't synced: show them and ask again.
                        state.update { it.copy(busy = false, linkedTo = conflicts, error = e.message) }
                        return@launch
                    }
                    c.products.linkBarcode(p, code, force = true)
                }
                if (res.row != p.row) c.sync.syncSoon() // rows moved in the sheet; refresh the local copy
                val message = if (res.alreadyLinked) "$code was already linked to ${p.label()}" else "Linked $code to ${p.label()}"
                state.value = LinkState(done = message)
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiException) {
                state.update { it.copy(busy = false, error = e.message ?: e.code) }
            } catch (e: Exception) {
                state.update { it.copy(busy = false, error = "Couldn't confirm the link. Check your internet and try again.") }
            }
        }
    }

    companion object {
        fun factory(c: AppContainer, barcode: String?, productId: String?) =
            viewModelFactory { initializer { LinkViewModel(c, barcode, productId) } }
    }
}

/** Link a barcode to a product: scan (or type) the barcode, choose the product, confirm. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LinkScreen(container: AppContainer, barcode: String?, productId: String?, onBack: () -> Unit) {
    val vm: LinkViewModel = viewModel(factory = LinkViewModel.factory(container, barcode, productId))
    val s by vm.state.collectAsStateWithLifecycle()
    val query by vm.query.collectAsStateWithLifecycle()
    val results by vm.results.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) { container.hardwareScanner.codes.collect { vm.setBarcode(it) } }

    Scaffold(topBar = {
        TopAppBar(
            title = { Text("Link barcode") },
            navigationIcon = {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
            },
        )
    }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).imePadding()) {
            val done = s.done
            val code = s.barcode
            when {
                done != null -> DoneCard(done, onNext = vm::next, onBack = onBack)
                code == null -> BarcodeStep(s, onBarcode = vm::setBarcode)
                else -> {
                    Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                        Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(code, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    if (s.linkedTo.isEmpty()) "Choose the product for this barcode"
                                    else "Already on: " + s.linkedTo.joinToString("; ") { it.label() },
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                            TextButton(onClick = vm::rescan) { Text("Rescan") }
                        }
                    }
                    OutlinedTextField(
                        value = query,
                        onValueChange = { vm.query.value = it },
                        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                        placeholder = { Text("Product, brand or category") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    )
                    if (results.isEmpty() && query.isNotBlank()) {
                        Text("No matches for \"$query\"", Modifier.padding(16.dp))
                    }
                    LazyColumn(Modifier.fillMaxSize()) {
                        items(results, key = { it.id }) { p ->
                            ProductRow(p, Modifier.clickable { vm.pick(p) })
                            HorizontalDivider()
                        }
                    }
                }
            }
        }
    }

    val product = s.product
    val code = s.barcode
    if (product != null && code != null) ConfirmDialog(s, product, code, onConfirm = vm::confirm, onCancel = vm::cancelPick)
}

@Composable
private fun BarcodeStep(s: LinkState, onBarcode: (String) -> Unit) {
    val context = LocalContext.current
    var hasCamera by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { hasCamera = it }
    LaunchedEffect(Unit) { if (!hasCamera) ask.launch(Manifest.permission.CAMERA) }
    var typed by rememberSaveable { mutableStateOf("") }

    Column(Modifier.fillMaxSize()) {
        Text(
            s.product?.let { "Scan the barcode for ${it.label()}" } ?: "Scan the barcode you want to link",
            Modifier.padding(16.dp),
            style = MaterialTheme.typography.titleMedium,
        )
        Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
            if (hasCamera) CameraScanner(onBarcode = onBarcode, modifier = Modifier.fillMaxSize())
            else Button(onClick = { ask.launch(Manifest.permission.CAMERA) }) { Text("Allow camera") }
        }
        s.error?.let { Text(it, Modifier.padding(horizontal = 16.dp, vertical = 8.dp), color = MaterialTheme.colorScheme.error) }
        Row(
            Modifier.fillMaxWidth().padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedTextField(
                value = typed,
                onValueChange = { typed = it },
                label = { Text("Or type the barcode") },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
            Button(onClick = { onBarcode(typed) }, enabled = typed.isNotBlank()) { Text("Next") }
        }
    }
}

@Composable
private fun ConfirmDialog(s: LinkState, p: ProductEntity, code: String, onConfirm: () -> Unit, onCancel: () -> Unit) {
    val already = s.linkedTo.any { it.identity() == p.identity() }
    val others = s.linkedTo.filter { it.identity() != p.identity() }
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(if (already) "Already linked" else "Link this barcode?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(code, style = MaterialTheme.typography.titleMedium)
                Text("${p.label()}\n${p.category} · ${peso(p.price)}")
                if (p.barcodes.isNotBlank() && !already) {
                    Text("This product already has ${p.barcodes}. The new barcode will be added to it.", style = MaterialTheme.typography.bodySmall)
                }
                if (!already && others.isNotEmpty()) {
                    Text(
                        "Warning: this barcode is also on " + others.joinToString("; ") { it.label() } +
                            ". Scanning it will show all of them.",
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                s.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                if (s.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            if (!already) Button(onClick = onConfirm, enabled = !s.busy) { Text(if (others.isEmpty()) "Link" else "Link anyway") }
        },
        dismissButton = { TextButton(onClick = onCancel, enabled = !s.busy) { Text(if (already) "OK" else "Cancel") } },
    )
}

@Composable
private fun DoneCard(message: String, onNext: () -> Unit, onBack: () -> Unit) {
    Card(
        Modifier.fillMaxWidth().padding(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(message, style = MaterialTheme.typography.titleMedium)
            Text("Saved to your sheet.", style = MaterialTheme.typography.bodyMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onNext) { Text("Link another") }
                OutlinedButton(onClick = onBack) { Text("Done") }
            }
        }
    }
}
