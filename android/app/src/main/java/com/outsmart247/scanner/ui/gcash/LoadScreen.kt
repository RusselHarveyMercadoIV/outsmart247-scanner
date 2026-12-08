package com.outsmart247.scanner.ui.gcash

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.outsmart247.scanner.AppContainer
import com.outsmart247.scanner.data.StoreTime
import com.outsmart247.scanner.data.remote.GcashRequest
import com.outsmart247.scanner.domain.FeePaid
import com.outsmart247.scanner.domain.Ids
import com.outsmart247.scanner.domain.Load
import com.outsmart247.scanner.domain.parseMoney
import com.outsmart247.scanner.domain.peso
import com.outsmart247.scanner.ui.common.AmountInput
import com.outsmart247.scanner.ui.common.BackButton
import com.outsmart247.scanner.ui.common.BigButton
import com.outsmart247.scanner.ui.common.Choices
import com.outsmart247.scanner.ui.common.Cue
import com.outsmart247.scanner.ui.common.SheetShape
import com.outsmart247.scanner.ui.theme.Charcoal
import com.outsmart247.scanner.ui.theme.CharcoalSoft
import com.outsmart247.scanner.ui.theme.Ink
import com.outsmart247.scanner.ui.theme.Slate
import com.outsmart247.scanner.ui.theme.Yellow
import kotlinx.coroutines.launch

/** Sell prepaid load sent from the GCash holder's account. The customer pays the load plus the store's charge in cash. */
@Composable
fun LoadScreen(container: AppContainer, onBack: () -> Unit) {
    var amountText by rememberSaveable { mutableStateOf("") }
    var gcashFee by rememberSaveable { mutableStateOf(true) }
    var customerNo by rememberSaveable { mutableStateOf("") }
    var confirming by remember { mutableStateOf<GcashRequest?>(null) }
    var saving by remember { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    val amount = parseMoney(amountText)?.takeIf { it > 0 }
    val small = amount != null && Load.isSmall(amount)
    val fee = if (small && gcashFee) 1.0 else 0.0
    val charge = amount?.let { Load.charge(it, fee) }

    Box(Modifier.fillMaxSize().background(Charcoal)) {
        Column(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
            Column(Modifier.padding(horizontal = 24.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    BackButton(onBack, color = CharcoalSoft, content = Color.White)
                    Text("Load", style = MaterialTheme.typography.titleLarge, color = Color.White)
                }
                Column {
                    Text("Load amount", style = MaterialTheme.typography.labelLarge, color = Color.White)
                    AmountInput(amountText, { amountText = it }, "Load amount", Color.White)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(10, 20, 50, 99, 100).forEach { v ->
                        val on = amount == v.toDouble()
                        Surface(
                            onClick = { container.feedback.play(Cue.TICK); amountText = v.toString() }, modifier = Modifier.weight(1f),
                            shape = CircleShape, color = if (on) Yellow else CharcoalSoft, contentColor = if (on) Ink else Color.White,
                        ) {
                            Box(Modifier.heightIn(min = 48.dp), contentAlignment = Alignment.Center) { Text("$v", style = MaterialTheme.typography.labelLarge) }
                        }
                    }
                }
            }
            Column(Modifier.fillMaxWidth().weight(1f).clip(SheetShape).background(Color.White).navigationBarsPadding()) {
                Column(
                    Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    if (amount == null || small) Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Does GCash charge a ₱1 fee?", style = MaterialTheme.typography.titleSmall)
                        Choices(listOf(true, false), gcashFee, { if (it) "Yes, ₱1" else "No" }, { gcashFee = it })
                        Text(
                            if (gcashFee) "GCash takes ₱1, so the charge is ₱5." else "No GCash fee, so the charge is ₱7.",
                            style = MaterialTheme.typography.bodyMedium, color = Slate,
                        )
                    } else {
                        Text("Loads of ₱100 and up always have a ₱10 charge.", style = MaterialTheme.typography.bodyMedium, color = Slate)
                    }
                    if (amount != null && charge != null) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Load charge", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, color = Slate)
                            Text(peso(charge), style = MaterialTheme.typography.titleLarge)
                        }
                        Row(
                            Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(Yellow).padding(horizontal = 20.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("Collect cash", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                            Text(peso(amount + charge), style = MaterialTheme.typography.displaySmall, maxLines = 1)
                        }
                    }
                    OutlinedTextField(
                        value = customerNo, onValueChange = { customerNo = it }, label = { Text("Customer number (optional)") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone), modifier = Modifier.fillMaxWidth(),
                    )
                }
                BigButton(
                    "Record load",
                    onClick = {
                        if (amount != null && charge != null) {
                            val t = StoreTime.now()
                            confirming = GcashRequest(
                                Ids.gcash(), t.date, t.time, Load.TYPE, amount, charge, FeePaid.CASH_ON_TOP.label,
                                customerNo = customerNo.filter { it.isDigit() || it == '+' }, gcashFee = fee,
                            )
                        }
                    },
                    enabled = amount != null, color = Ink,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp),
                )
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 96.dp))
    }

    confirming?.let { r ->
        AlertDialog(
            onDismissRequest = { if (!saving) confirming = null },
            title = { Text("Load ${peso(r.amount)}") },
            text = {
                Text(
                    "Collect ${peso(r.amount + r.fee)} cash from the customer." +
                        "\nSend ${peso(r.amount)} load from the GCash holder's account" +
                        (if (r.gcashFee > 0) " (GCash takes ${peso(r.gcashFee)})." else ".") +
                        (if (r.customerNo.isNotEmpty()) "\nTo ${r.customerNo}" else ""),
                    style = MaterialTheme.typography.bodyLarge,
                )
            },
            confirmButton = {
                Button(enabled = !saving, colors = ButtonDefaults.buttonColors(containerColor = Ink), onClick = {
                    saving = true
                    scope.launch {
                        val error = runCatching { container.outbox.enqueueGcash(r) }.exceptionOrNull()
                        container.feedback.play(if (error == null) Cue.SAVED else Cue.ERROR)
                        saving = false
                        confirming = null
                        if (error == null) { amountText = ""; customerNo = "" }
                        snackbar.showSnackbar(if (error == null) "Load saved." else "Not saved: ${error.message}")
                    }
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { confirming = null }, enabled = !saving) { Text("Cancel") } },
        )
    }
}
