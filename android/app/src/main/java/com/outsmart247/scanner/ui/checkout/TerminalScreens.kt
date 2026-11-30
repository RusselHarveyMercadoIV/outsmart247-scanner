package com.outsmart247.scanner.ui.checkout

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.outsmart247.scanner.AppContainer
import com.outsmart247.scanner.data.StoreTime
import com.outsmart247.scanner.domain.*
import com.outsmart247.scanner.ui.common.*
import com.outsmart247.scanner.ui.theme.*
import kotlinx.coroutines.launch
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Shown to the customer before the terminal is charged. Nothing is recorded here. */
@Composable
fun InvoiceScreen(container: AppContainer, onBack: () -> Unit, onTerminal: () -> Unit) {
    val cart by container.cart.cart.collectAsStateWithLifecycle()
    val now = rememberSaveable { LocalDateTime.now(ZoneId.of("Asia/Manila")).format(DateTimeFormatter.ofPattern("MMM d, yyyy, h:mm a", Locale.ENGLISH)) }
    LaunchedEffect(Unit) { if (container.cart.cart.value.lines.isEmpty()) onBack() }
    Column(Modifier.fillMaxSize().background(Green).statusBarsPadding().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 8.dp)) {
        BackButton(onBack, color = GreenDeep, content = Color.White)
        Column(
            Modifier.fillMaxWidth().weight(1f).padding(vertical = 14.dp).clip(MaterialTheme.shapes.extraLarge).background(Color.White).padding(22.dp),
        ) {
            Row {
                Column(Modifier.weight(1f)) {
                    Text("Outsmart247", style = MaterialTheme.typography.headlineMedium)
                    Text(now, style = MaterialTheme.typography.bodySmall, color = Slate)
                    Text(cart.saleId, style = MaterialTheme.typography.bodySmall, color = Slate)
                }
                Text("Invoice", style = MaterialTheme.typography.titleMedium)
            }
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                cart.lines.forEach { l ->
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Column(Modifier.weight(1f)) {
                            Text(l.product, style = MaterialTheme.typography.titleSmall)
                            Text(
                                listOf(l.size, "${l.qty} at ${peso(l.price)}").filter { it.isNotBlank() }.joinToString(", "),
                                style = MaterialTheme.typography.bodySmall, color = Slate,
                            )
                        }
                        Text(peso(l.total), style = MaterialTheme.typography.titleSmall)
                    }
                }
            }
            HorizontalDivider(thickness = 2.dp)
            Spacer(Modifier.height(12.dp))
            AmountRow("Subtotal", cart.total)
            AmountRow("Convenience fee (3%)", Terminal.fee(cart.total))
            Column(
                Modifier.padding(top = 12.dp).fillMaxWidth().clip(MaterialTheme.shapes.large).background(Yellow).padding(horizontal = 20.dp, vertical = 12.dp),
            ) {
                Text("Total to pay", style = MaterialTheme.typography.titleMedium)
                BigAmount(peso(Terminal.charged(cart.total)))
            }
        }
        BigButton("Go to terminal", onTerminal, Modifier.fillMaxWidth(), enabled = cart.lines.isNotEmpty(), color = Ink)
    }
}

@Composable
private fun AmountRow(label: String, amount: Double) {
    Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Text(peso(amount), style = MaterialTheme.typography.titleMedium)
    }
}

/** The amount to key into the terminal. The sale is recorded only once the cashier confirms it was approved. */
@Composable
fun TerminalScreen(container: AppContainer, onBack: () -> Unit, onSale: () -> Unit, onHome: () -> Unit) {
    val cart by container.cart.cart.collectAsStateWithLifecycle()
    var refNo by rememberSaveable { mutableStateOf("") }
    var savedTotal by rememberSaveable { mutableStateOf<Double?>(null) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val charged = remember { Terminal.charged(container.cart.cart.value.total) }

    val saved = savedTotal
    if (saved != null) {
        BackHandler { onSale() }
        Column(Modifier.fillMaxSize().background(Green).statusBarsPadding()) {
            Column(Modifier.weight(1f).padding(24.dp), verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.Bottom)) {
                Text("Sale saved", style = MaterialTheme.typography.headlineLarge, color = Color.White)
                BigAmount(peso(Terminal.charged(saved)), color = Color.White)
                Text("Paid on the terminal", style = MaterialTheme.typography.bodyLarge, color = Color.White)
            }
            Column(
                Modifier.fillMaxWidth().clip(SheetShape).background(Color.White).navigationBarsPadding().padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                AmountRow("GCash fee", Terminal.fee(saved))
                AmountRow("Holder owes the store, unpaid", saved)
                BigButton("New sale", onSale, Modifier.fillMaxWidth())
                TextButton(onHome, Modifier.fillMaxWidth()) { Text("Done", color = Ink) }
            }
        }
        return
    }
    LaunchedEffect(Unit) { if (container.cart.cart.value.lines.isEmpty()) onSale() }
    // While the sale is being saved, leaving would hide whether it was recorded.
    BackHandler(enabled = saving) {}
    Column(Modifier.fillMaxSize().background(Charcoal).statusBarsPadding().imePadding()) {
        Column(Modifier.weight(1f).padding(horizontal = 24.dp, vertical = 8.dp)) {
            BackButton({ if (!saving) onBack() }, color = CharcoalSoft, content = Color.White)
            Spacer(Modifier.weight(1f))
            Text("Charge on the terminal", style = MaterialTheme.typography.titleLarge, color = Color.White)
            BigAmount(peso(charged), color = Color.White)
            Spacer(Modifier.height(16.dp))
        }
        Column(
            Modifier.fillMaxWidth().clip(SheetShape).background(Color.White).navigationBarsPadding().padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            OutlinedTextField(
                value = refNo, onValueChange = { refNo = it.take(40) }, label = { Text("Reference number (optional)") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth(),
            )
            error?.let { Text(it, color = RedDeep) }
            BigButton(
                "Payment approved",
                onClick = {
                    if (!saving) {
                        saving = true
                        scope.launch {
                            runCatching { container.cart.completeTerminal(charged, plainText(refNo)) }
                                .onSuccess { if (it != null) { container.feedback.play(Cue.APPROVED); savedTotal = it.total } }
                                .onFailure { container.feedback.play(Cue.ERROR); error = "Sale not saved: ${it.message}" }
                            saving = false
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth(), enabled = !saving && cart.lines.isNotEmpty(), color = Green,
            )
            TextButton({ container.feedback.play(Cue.REMOVED); onSale() }, Modifier.fillMaxWidth(), enabled = !saving) { Text("Declined, back to sale", color = RedDeep) }
        }
    }
}
