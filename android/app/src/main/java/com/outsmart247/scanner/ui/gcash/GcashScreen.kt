package com.outsmart247.scanner.ui.gcash

import com.outsmart247.scanner.ui.common.Cue
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.material3.ButtonDefaults
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import com.outsmart247.scanner.ui.common.AmountInput
import com.outsmart247.scanner.ui.common.BackButton
import com.outsmart247.scanner.ui.common.Choices
import com.outsmart247.scanner.ui.common.SheetShape
import com.outsmart247.scanner.ui.theme.Green
import com.outsmart247.scanner.ui.theme.GreenDeep
import com.outsmart247.scanner.ui.theme.Ink
import com.outsmart247.scanner.ui.theme.Slate
import com.outsmart247.scanner.ui.theme.Yellow
import com.outsmart247.scanner.ui.common.BigButton
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
@Composable
fun GcashScreen(container: AppContainer, onBack: () -> Unit, onSettlement: () -> Unit) {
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

    Box(Modifier.fillMaxSize().background(Green)) {
        Column(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
            Column(Modifier.padding(horizontal = 24.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    BackButton(onBack, color = GreenDeep, content = Color.White)
                    Text("GCash", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, color = Color.White)
                    Surface(onClick = onSettlement, color = Yellow, contentColor = Ink, shape = CircleShape) {
                        Box(Modifier.heightIn(min = 48.dp).padding(horizontal = 18.dp), contentAlignment = Alignment.Center) {
                            Text("Settlement", style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
                Choices(
                    GcashType.entries, type, { it.label }, { type = it; feePaid = FeePaid.optionsFor(it).first() },
                    on = Color.White, onText = Ink, off = GreenDeep, offText = Color.White,
                )
                Column {
                    Text("Amount", style = MaterialTheme.typography.labelLarge, color = Color.White)
                    AmountInput(amountText, { amountText = it; feeText = null }, "Amount", Color.White)
                }
            }
            Column(Modifier.fillMaxWidth().weight(1f).clip(SheetShape).background(Color.White).navigationBarsPadding()) {
                Column(
                    Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    val cashIn = type == GcashType.CASH_IN
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(if (cashIn) "Customer pays the fee in person" else "How is the fee paid?", style = MaterialTheme.typography.titleSmall)
                        if (!cashIn) Choices(FeePaid.optionsFor(type), feePaid, { it.short }, { feePaid = it })
                        val help = when {
                            cashIn -> if (amount != null && fee != null) "${peso(amount)} to send plus the ${peso(fee)} fee." else null
                            feePaid == FeePaid.DEDUCTED -> "The fee is taken out of the cash you give."
                            feePaid == FeePaid.CASH_ON_TOP -> "Customer hands you the fee here at the store."
                            else -> "Customer sends the fee together with the amount."
                        }
                        if (help != null) Text(help, style = MaterialTheme.typography.bodyMedium, color = Slate)
                    }
                    Field("Fee (₱)", feeText ?: if (suggested > 0) suggested.toLong().toString() else "", KeyboardType.Decimal) { feeText = it }
                    if (valid && amount != null && fee != null) {
                        val flows = Gcash.flows(type, feePaid, amount, fee)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(if (flows.wallet >= 0) "Receive in GCash" else "Send in GCash", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, color = Slate)
                            Text(peso(kotlin.math.abs(flows.wallet)), style = MaterialTheme.typography.titleLarge)
                        }
                        val feeInHand = !cashIn && feePaid == FeePaid.CASH_ON_TOP && fee > 0
                        if (feeInHand) Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Collect fee in person", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, color = Slate)
                            Text(peso(fee), style = MaterialTheme.typography.titleLarge)
                        }
                        Row(
                            Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(Yellow).padding(horizontal = 20.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(if (flows.drawer >= 0 && !feeInHand) "Collect cash" else "Give cash", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                            Text(peso(if (feeInHand) amount else kotlin.math.abs(flows.drawer)), style = MaterialTheme.typography.displaySmall, maxLines = 1)
                        }
                    }
                    var details by rememberSaveable { mutableStateOf(false) }
                    if (details) {
                        Field("Reference number", refNo, KeyboardType.Number) { refNo = it }
                        Field("Customer number", customerNo, KeyboardType.Phone) { customerNo = it }
                        Field("Notes", notes, KeyboardType.Text) { notes = it }
                    } else {
                        TextButton(onClick = { details = true }) { Text("Add reference or notes", color = Green) }
                    }
                }
                BigButton(
                    "Record ${type.label.lowercase()}",
                    onClick = {
                        if (amount != null && fee != null) {
                            val t = StoreTime.now()
                            confirming = GcashRequest(
                                Ids.gcash(), t.date, t.time, type.label, amount, fee, feePaid.label,
                                refNo.trim(), customerNo.trim(), plainText(notes),
                            )
                        }
                    },
                    enabled = valid, color = Green,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp),
                )
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 96.dp))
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
                    (if (r.type == GcashType.CASH_OUT.label && r.feePaid == FeePaid.CASH_ON_TOP.label)
                        "Give the customer ${peso(r.amount)} cash." + (if (r.fee > 0) "\nCollect the ${peso(r.fee)} fee in person." else "")
                    else if (flows.drawer >= 0) "Collect ${peso(flows.drawer)} cash from the customer." else "Give the customer ${peso(-flows.drawer)} cash.") +
                        "\n" + (if (flows.wallet >= 0) "Receive ${peso(flows.wallet)} in GCash." else "Send ${peso(-flows.wallet)} in GCash.") +
                        "\nFee ${peso(r.fee)} (${FeePaid.entries.first { it.label == r.feePaid }.short})",
                    style = MaterialTheme.typography.bodyLarge,
                )
            },
            confirmButton = {
                Button(enabled = !saving, colors = ButtonDefaults.buttonColors(containerColor = Green), onClick = {
                    saving = true
                    scope.launch {
                        val error = runCatching { container.outbox.enqueueGcash(r) }.exceptionOrNull()
                        container.feedback.play(if (error == null) Cue.SAVED else Cue.ERROR)
                        saving = false
                        confirming = null
                        if (error == null) {
                            amountText = ""; feeText = null; refNo = ""; customerNo = ""; notes = ""
                        }
                        if (error != null) snackbar.showSnackbar("Not saved: ${error.message}")
                        else if (snackbar.showSnackbar("Saved, unpaid until settled.", "Settle", duration = SnackbarDuration.Long) == SnackbarResult.ActionPerformed) onSettlement()
                    }
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { confirming = null }, enabled = !saving) { Text("Cancel") } },
        )
    }
}

@Composable
private fun Field(label: String, value: String, type: KeyboardType, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value, onValueChange = onChange, label = { Text(label) }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = type), modifier = Modifier.fillMaxWidth(),
    )
}
