package com.outsmart247.scanner.ui.link

import com.outsmart247.scanner.ui.common.Cue
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.material.icons.filled.Check
import androidx.compose.ui.graphics.Color
import com.outsmart247.scanner.ui.common.BackButton
import com.outsmart247.scanner.ui.common.BigButton
import com.outsmart247.scanner.ui.common.Choices
import com.outsmart247.scanner.ui.common.SearchField
import com.outsmart247.scanner.ui.common.SystemBars
import com.outsmart247.scanner.ui.theme.Green
import com.outsmart247.scanner.ui.theme.Ink
import com.outsmart247.scanner.ui.theme.RedDeep
import com.outsmart247.scanner.ui.theme.Slate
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
    /** chosen product; with a barcode set, the link button is shown */
    val product: ProductEntity? = null,
    /** products that already have this barcode */
    val linkedTo: List<ProductEntity> = emptyList(),
    val busy: Boolean = false,
    val error: String? = null,
    val done: String? = null,
)

private fun ProductEntity.label() = listOf(product, brand, size).filter { it.isNotBlank() }.joinToString(", ")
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
            if (barcode != null) setBarcode(barcode, quiet = true)
        }
    }

    fun setBarcode(raw: String, quiet: Boolean = false) {
        val s = state.value
        if (s.barcode != null || s.done != null) return // already holding one; ignore further camera reads
        val code = linkableBarcode(raw)
        if (code == null) {
            if (s.error == null) c.feedback.play(Cue.ERROR)
            state.update { it.copy(error = "That isn't a product barcode.") }
            return
        }
        if (!quiet) c.feedback.play(Cue.SCAN)
        viewModelScope.launch {
            val linked = c.products.findByBarcode(code)
            state.update { if (it.barcode != null) it else it.copy(barcode = code, linkedTo = linked, error = null) }
        }
    }

    fun pick(p: ProductEntity) = state.update { if (it.busy) it else it.copy(product = p, error = null) }

    fun rescan() = state.update { if (it.busy) it else it.copy(barcode = null, linkedTo = emptyList(), error = null) }

    /** Called from the panel, where every product in [LinkState.linkedTo] is shown as a warning. */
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
                        c.feedback.play(Cue.ERROR)
                        state.update { it.copy(busy = false, linkedTo = conflicts, error = e.message) }
                        return@launch
                    }
                    c.products.linkBarcode(p, code, force = true)
                }
                if (res.row != p.row) c.sync.syncSoon() // rows moved in the sheet; refresh the local copy
                val message = if (res.alreadyLinked) "$code was already linked to ${p.label()}" else "Linked $code to ${p.label()}"
                c.feedback.play(Cue.SAVED)
                state.value = LinkState(done = message)
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiException) {
                c.feedback.play(Cue.ERROR)
                state.update { it.copy(busy = false, error = e.message ?: e.code) }
            } catch (e: Exception) {
                c.feedback.play(Cue.ERROR)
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
@Composable
fun LinkScreen(container: AppContainer, barcode: String?, productId: String?, onBack: () -> Unit) {
    val vm: LinkViewModel = viewModel(factory = LinkViewModel.factory(container, barcode, productId))
    val s by vm.state.collectAsStateWithLifecycle()
    val query by vm.query.collectAsStateWithLifecycle()
    val results by vm.results.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) { container.hardwareScanner.codes.collect { vm.setBarcode(it) } }

    val done = s.done
    val code = s.barcode
    SystemBars(lightIcons = done != null)
    if (done != null) {
        Column(
            Modifier.fillMaxSize().background(Green).statusBarsPadding().navigationBarsPadding().padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Spacer(Modifier.weight(1f))
            Icon(Icons.Filled.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(64.dp))
            Text("Barcode linked", style = MaterialTheme.typography.headlineLarge, color = Color.White)
            Text("$done. Saved to your sheet.", style = MaterialTheme.typography.bodyLarge, color = Color.White)
            Spacer(Modifier.weight(1f))
            Choices(listOf("Done"), "Done", { it }, { onBack() }, on = Color.White, onText = Ink)
        }
        return
    }
    Column(Modifier.fillMaxSize().background(Color.White).statusBarsPadding().navigationBarsPadding().imePadding().padding(top = 8.dp)) {
        Row(Modifier.padding(horizontal = 24.dp), verticalAlignment = Alignment.CenterVertically) {
            BackButton(onBack)
            Spacer(Modifier.weight(1f))
            if (code != null) TextButton(onClick = vm::rescan, enabled = !s.busy) { Text("Rescan") }
        }
        if (code == null) {
            BarcodeStep(s, onBarcode = { vm.setBarcode(it) })
        } else {
            Column(Modifier.padding(start = 24.dp, end = 24.dp, top = 14.dp, bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Column {
                    Text("Which product?", style = MaterialTheme.typography.headlineLarge)
                    Text("Barcode $code", color = Slate)
                }
                SearchField(query, { vm.query.value = it })
            }
            if (results.isEmpty() && query.isNotBlank()) Text("No matches for \"$query\"", Modifier.padding(horizontal = 24.dp), color = Slate)
            LazyColumn(Modifier.fillMaxWidth().weight(1f).padding(horizontal = 12.dp)) {
                items(results, key = { it.id }) { p -> ProductRow(p, onClick = { vm.pick(p) }, selected = s.product?.id == p.id) }
            }
            s.product?.let { LinkPanel(s, it, onLink = vm::confirm) }
        }
    }
}

/** What will be linked, anything to watch out for, and the button that does it. */
@Composable
private fun LinkPanel(s: LinkState, p: ProductEntity, onLink: () -> Unit) {
    val already = s.linkedTo.any { it.identity() == p.identity() }
    val others = s.linkedTo.filter { it.identity() != p.identity() }
    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("${p.label()}, ${peso(p.price)}", style = MaterialTheme.typography.titleSmall)
        if (already) {
            Text("This product already has this barcode.", color = Green)
        } else {
            if (p.barcodes.isNotBlank()) Text("It already has ${p.barcodes}. The new barcode will be added.", color = Slate)
            if (others.isNotEmpty()) Text(
                "This barcode is also on " + others.joinToString("; ") { it.label() } + ". Scanning it will show all of them.",
                color = RedDeep,
            )
        }
        s.error?.let { Text(it, color = RedDeep) }
        BigButton(
            if (s.busy) "Linking" else if (others.isEmpty()) "Link barcode" else "Link anyway",
            onLink, Modifier.fillMaxWidth(), enabled = !s.busy && !already,
        )
    }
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
            s.product?.let { "Scan the barcode for ${it.label()}" } ?: "Scan the barcode",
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
                label = { Text("Or type it") },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
            Button(onClick = { onBarcode(typed) }, enabled = typed.isNotBlank()) { Text("Next") }
        }
    }
}
