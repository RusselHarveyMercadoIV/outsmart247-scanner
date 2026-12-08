package com.outsmart247.scanner.ui.uploads

import android.text.format.DateUtils
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.outsmart247.scanner.AppContainer
import com.outsmart247.scanner.data.local.OutboxEntity
import com.outsmart247.scanner.data.remote.GcashRequest
import com.outsmart247.scanner.data.remote.LoadRequest
import com.outsmart247.scanner.data.remote.LinkBarcodeRequest
import com.outsmart247.scanner.data.remote.SaleRequest
import com.outsmart247.scanner.data.remote.TerminalSaleRequest
import com.outsmart247.scanner.domain.money
import com.outsmart247.scanner.domain.peso
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json

private val json = Json { ignoreUnknownKeys = true; explicitNulls = false }

private fun describe(item: OutboxEntity): String = runCatching {
    if (item.action == "recordSale") {
        val r = json.decodeFromString<SaleRequest>(item.payload)
        "Sale ${peso(money(r.items.sumOf { money(it.qty * it.price) }))}: " + r.items.joinToString { "${it.qty.toInt()}× ${it.product}" }
    } else if (item.action == "recordTerminalSale") {
        val r = json.decodeFromString<TerminalSaleRequest>(item.payload)
        "Terminal sale, charged ${peso(r.charged)}: " + r.items.joinToString { "${it.qty.toInt()}× ${it.product}" }
    } else if (item.action == "recordLoad") {
        val r = json.decodeFromString<LoadRequest>(item.payload)
        "Load ${peso(r.amount)}, charge ${peso(r.charge)}" + if (r.customerNo.isNotEmpty()) " to ${r.customerNo}" else ""
    } else if (item.action == "linkBarcode") {
        val r = json.decodeFromString<LinkBarcodeRequest>(item.payload)
        "Link ${r.barcode} to " + listOf(r.product, r.brand, r.size).filter { it.isNotBlank() }.joinToString(", ")
    } else {
        val r = json.decodeFromString<GcashRequest>(item.payload)
        "${r.type} ${peso(r.amount)}, fee ${peso(r.fee)}"
    }
}.getOrDefault(item.id)

/** Sales and GCash entries that haven't reached the sheet yet. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UploadsScreen(container: AppContainer, onBack: () -> Unit) {
    val items by container.outbox.all.collectAsStateWithLifecycle(emptyList())
    var deleting by remember { mutableStateOf<OutboxEntity?>(null) }
    val scope = rememberCoroutineScope()
    Scaffold(topBar = {
        TopAppBar(
            title = { Text("Uploads") },
            navigationIcon = {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
            },
            actions = { if (items.isNotEmpty()) TextButton(onClick = { scope.launch { container.outbox.retryAll() } }) { Text("Retry all") } },
        )
    }) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding)) {
            if (items.isEmpty()) item { Text("Everything is uploaded to the sheet.", Modifier.padding(16.dp)) }
            items(items, key = { it.id }) { item ->
                Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                    Text(describe(item), style = MaterialTheme.typography.titleSmall)
                    Text(
                        "${item.id} · " + DateUtils.getRelativeTimeSpanString(item.createdAt) + if (item.failed) " · rejected" else " · waiting",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    item.lastError?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
                    if (item.failed) Row {
                        if (item.action == "linkBarcode" && item.lastError?.startsWith("BARCODE_IN_USE") == true) {
                            TextButton(onClick = { scope.launch { container.outbox.linkAnyway(item) } }) { Text("Link anyway") }
                        }
                        TextButton(onClick = { deleting = item }) { Text("Delete") }
                    }
                }
                HorizontalDivider()
            }
        }
    }
    deleting?.let { item ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Delete this entry?") },
            text = { Text("${describe(item)}\n\nIt will not be recorded in the sheet. This can't be undone.") },
            confirmButton = { Button(onClick = { deleting = null; scope.launch { container.outbox.delete(item.id) } }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Keep") } },
        )
    }
}
