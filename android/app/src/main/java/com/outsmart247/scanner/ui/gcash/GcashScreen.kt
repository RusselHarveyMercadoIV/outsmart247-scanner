package com.outsmart247.scanner.ui.gcash

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.outsmart247.scanner.AppContainer
import com.outsmart247.scanner.data.StoreTime
import com.outsmart247.scanner.data.remote.GcashRequest
import com.outsmart247.scanner.domain.FeePaid
import com.outsmart247.scanner.domain.Gcash
import com.outsmart247.scanner.domain.GcashType
import com.outsmart247.scanner.domain.Ids
import com.outsmart247.scanner.domain.parseMoney
import com.outsmart247.scanner.domain.peso
import com.outsmart247.scanner.domain.plainText
import kotlinx.coroutines.launch

/** Log a GCash cash-in or cash-out. The app only records it; the transfer itself happens in GCash. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GcashScreen(container: AppContainer, onBack: () -> Unit) {
    var type by rememberSaveable { mutableStateOf(GcashType.CASH_IN) }
    var feePaid by rememberSaveable { mutableStateOf(FeePaid.CASH_ON_TOP) }
    var amountText by rememberSaveable { mutableStateOf("") }
    /** null = use the suggested fee */
    var feeText by rememberSaveable { mutableStateOf<String?>(null) }
    var refNo by rememberSaveable { mutableStateOf("") }
    var customerNo by rememberSaveable { mutableStateOf("") }
    var notes by rememberSaveable { mutableStateOf("") }
    var confirming by remember { mutableStateOf<GcashRequest?>(null) }
    var saving by remember { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    val amount = parseMoney(amountText)?.takeIf { it > 0 }
    val suggested = Gcash.suggestedFee(amount ?: 0.0)
    val fee = feeText.let { if (it == null) suggested else parseMoney(it) }
    val valid = amount != null && fee != null && !(feePaid == FeePaid.DEDUCTED && fee > amount)

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("GCash") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GcashType.entries.forEach { t ->
                    FilterChip(
                        selected = t == type,
                        onClick = { type = t; feePaid = FeePaid.optionsFor(t).first() },
                        label = { Text(t.label) },
                    )
                }
            }
            Field("Amount", amountText, KeyboardType.Decimal) { amountText = it; feeText = null }
            Field("Fee (₱5 per ₱500, editable)", feeText ?: if (suggested > 0) suggested.toLong().toString() else "", KeyboardType.Decimal) { feeText = it }
            Text("Fee paid", style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FeePaid.optionsFor(type).forEach { f -> FilterChip(selected = f == feePaid, onClick = { feePaid = f }, label = { Text(f.label) }) }
            }
            if (valid && amount != null && fee != null) {
                val flows = Gcash.flows(type, feePaid, amount, fee)
                Text("Cash drawer ${signed(flows.drawer)} · GCash wallet ${signed(flows.wallet)}", style = MaterialTheme.typography.titleMedium)
            }
            Field("Ref No. (optional)", refNo, KeyboardType.Number) { refNo = it }
            Field("Customer No. (optional)", customerNo, KeyboardType.Phone) { customerNo = it }
            Field("Notes (optional)", notes, KeyboardType.Text) { notes = it }
            Button(
                onClick = {
                    if (amount != null && fee != null) {
                        val t = StoreTime.now()
                        confirming = GcashRequest(
                            Ids.gcash(), t.date, t.time, type.label, amount, fee, feePaid.label,
                            refNo.trim(), customerNo.trim(), plainText(notes),
                        )
                    }
                },
                enabled = valid,
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
            ) { Text("Record ${type.label}") }
        }
    }

    confirming?.let { r ->
        val flows = Gcash.flows(
            GcashType.entries.first { it.label == r.type }, FeePaid.entries.first { it.label == r.feePaid }, r.amount, r.fee,
        )
        AlertDialog(
            onDismissRequest = { if (!saving) confirming = null },
            title = { Text("${r.type} ${peso(r.amount)}") },
            text = {
                Text(
                    (if (flows.drawer >= 0) "Collect ${peso(flows.drawer)} cash from the customer." else "Give the customer ${peso(-flows.drawer)} cash.") +
                        "\n" + (if (flows.wallet >= 0) "Receive ${peso(flows.wallet)} in GCash." else "Send ${peso(-flows.wallet)} in GCash.") +
                        "\nFee ${peso(r.fee)} (${r.feePaid})",
                    style = MaterialTheme.typography.bodyLarge,
                )
            },
            confirmButton = {
                Button(enabled = !saving, onClick = {
                    saving = true
                    scope.launch {
                        val error = runCatching { container.outbox.enqueueGcash(r) }.exceptionOrNull()
                        saving = false
                        confirming = null
                        if (error == null) {
                            amountText = ""; feeText = null; refNo = ""; customerNo = ""; notes = ""
                        }
                        snackbar.showSnackbar(if (error == null) "Saved. It uploads to your sheet automatically." else "Not saved: ${error.message}")
                    }
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { confirming = null }, enabled = !saving) { Text("Cancel") } },
        )
    }
}

private fun signed(v: Double) = (if (v > 0) "+" else "") + peso(v)

@Composable
private fun Field(label: String, value: String, type: KeyboardType, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value, onValueChange = onChange, label = { Text(label) }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = type), modifier = Modifier.fillMaxWidth(),
    )
}
