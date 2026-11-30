package com.outsmart247.scanner.ui.gcash

import com.outsmart247.scanner.ui.common.Cue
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import com.outsmart247.scanner.data.remote.ApiException
import com.outsmart247.scanner.data.remote.SettlementRequest
import com.outsmart247.scanner.data.remote.SettlementResult
import kotlinx.coroutines.CancellationException
import java.time.LocalDate
import java.time.temporal.ChronoUnit

private fun plain(v: Double) = if (v == Math.rint(v)) v.toLong().toString() else "%.2f".format(java.util.Locale.ROOT, v)

private fun message(e: Exception) = if ((e as? ApiException)?.code == "UNKNOWN_ACTION")
    "Your Apps Script needs the new Code.gs. Paste it and deploy a new version." else e.message ?: "No connection."

/** Unpaid terminal sales, cash-outs and cash-ins. Tick what's being settled and record the cash that changes hands. */
@Composable
fun SettlementScreen(container: AppContainer, onBack: () -> Unit) {
    var data by remember { mutableStateOf<SettlementResult?>(null) }
    var picked by remember { mutableStateOf(setOf<String>()) }
    var amountText by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var confirming by remember { mutableStateOf<SettlementRequest?>(null) }
    val queued by container.outbox.all.collectAsStateWithLifecycle(emptyList())
    val waiting = queued.filter { it.action != "linkBarcode" } // links don't change what is owed
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    suspend fun load() {
        busy = true
        data = null
        picked = emptySet()
        amountText = ""
        try {
            data = container.settlement.load()
            error = null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = message(e)
        }
        busy = false
    }
    LaunchedEffect(Unit) { load() }

    val d = data
    val open = Settlement.netted(d?.items.orEmpty())
    val cancelled = d?.items.orEmpty().let { all ->
        minOf(money(all.filter { it.toStore }.sumOf { it.remaining }), money(all.filterNot { it.toStore }.sumOf { it.remaining }))
    }
    val chosen = open.filter { it.id in picked }
    val net = Settlement.net(chosen)
    val cash = parseMoney(amountText)
    val lines = cash?.let { Settlement.lines(chosen, it) }

    Box(Modifier.fillMaxSize().background(Yellow)) {
        Column(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
            Column(Modifier.padding(horizontal = 24.dp, vertical = 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    BackButton({ if (!busy || data == null) onBack() }, color = Color.White)
                    Text(
                        when { d == null -> "GCash settlement"; d.balance > 0 -> "Holder owes the store"; d.balance < 0 -> "Store owes the holder"; else -> "All settled" },
                        style = MaterialTheme.typography.titleLarge,
                    )
                }
                if (d != null) Text(peso(kotlin.math.abs(d.balance)), style = MaterialTheme.typography.displayLarge, maxLines = 1)
            }
            Column(
                Modifier.fillMaxWidth().weight(1f).clip(SheetShape).background(Color.White).navigationBarsPadding().padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                LazyColumn(Modifier.fillMaxWidth().weight(1f)) {
                    if (d == null) item {
                        if (busy) Text("Reading your sheet…", Modifier.padding(12.dp), style = MaterialTheme.typography.bodyLarge)
                        else Column(Modifier.padding(12.dp)) {
                            Text(error.orEmpty(), style = MaterialTheme.typography.bodyLarge, color = RedDeep)
                            TextButton({ scope.launch { load() } }) { Text("Try again") }
                        }
                    } else {
                        if (waiting.isNotEmpty()) item {
                            Text(
                                "${waiting.size} saved on this phone ${if (waiting.size == 1) "isn't" else "aren't"} in the sheet yet, so this may be incomplete.",
                                Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall, color = RedDeep,
                            )
                        }
                        items(open) { item ->
                            ItemRow(item, item.id in picked) {
                                if (!busy) {
                                    container.feedback.play(Cue.TICK)
                                    picked = if (item.id in picked) picked - item.id else picked + item.id
                                    val now = open.filter { it.id in picked }
                                    amountText = if (now.isEmpty()) "" else plain(kotlin.math.abs(Settlement.net(now)))
                                }
                            }
                        }
                        if (cancelled > 0) item {
                            Text(
                                (if (open.isEmpty()) "${peso(cancelled)} cancelled out on each side."
                                else if (open[0].toStore) "${peso(cancelled)} the store owed the holder is already deducted."
                                else "${peso(cancelled)} the holder owed the store is already deducted."),
                                Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall, color = Slate,
                            )
                        }
                        if (open.isEmpty()) item { Text("Nothing is unpaid.", Modifier.padding(12.dp), style = MaterialTheme.typography.bodyLarge) }
                        if (d.other != 0.0) item {
                            Row(Modifier.padding(12.dp)) {
                                Text("Paid ahead or not listed", Modifier.weight(1f), color = Slate)
                                Text(peso(d.other), color = Slate)
                            }
                        }
                    }
                }
                if (chosen.isNotEmpty()) {
                    Column(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(Mist).padding(horizontal = 20.dp, vertical = 6.dp)) {
                        Text(
                            if (net > 0) "Holder pays the store" else if (net < 0) "Store pays the holder" else "They cancel out, no cash",
                            style = MaterialTheme.typography.labelLarge, color = Slate,
                        )
                        AmountInput(amountText, { if (!busy) amountText = it }, "Cash handed over", Ink)
                    }
                    BigButton(
                        "Record settlement",
                        onClick = { lines?.let { confirming = SettlementRequest(Ids.settlement(), StoreTime.now().date, it) } },
                        modifier = Modifier.fillMaxWidth(), enabled = lines != null && !busy, color = Green,
                    )
                }
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding())
    }

    confirming?.let { r ->
        val paid = r.lines.sumOf { if (it.direction == HOLDER_PAID_STORE) it.amount else -it.amount }
        AlertDialog(
            onDismissRequest = { confirming = null },
            title = { Text("Record settlement?") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        when {
                            money(paid) > 0 -> "Holder gives the store ${peso(money(paid))}."
                            money(paid) < 0 -> "Store gives the holder ${peso(money(-paid))}."
                            else -> "No cash changes hands."
                        },
                        style = MaterialTheme.typography.titleMedium,
                    )
                    r.lines.forEach { l ->
                        val item = chosen.firstOrNull { it.id == l.id }
                        val part = item != null && l.amount < item.remaining
                        Text("${item?.type ?: l.id}: ${peso(l.amount)}" + if (part) " of ${peso(item?.remaining)}" else "")
                    }
                }
            },
            confirmButton = {
                Button(colors = ButtonDefaults.buttonColors(containerColor = Green), enabled = !busy, onClick = {
                    confirming = null
                    busy = true
                    scope.launch {
                        val failure = try {
                            container.settlement.record(r)
                            null
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            e
                        }
                        container.feedback.play(if (failure == null) Cue.SALE else Cue.ERROR)
                        // Reload either way: after a lost reply, the list shows whether it was recorded.
                        load()
                        snackbar.showSnackbar(
                            if (failure == null) "Settlement recorded."
                            else "${message(failure)} Check the list before trying again.",
                        )
                    }
                }) { Text("Record") }
            },
            dismissButton = { TextButton({ confirming = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun ItemRow(item: SettleItem, on: Boolean, onClick: () -> Unit) {
    val days = runCatching { ChronoUnit.DAYS.between(LocalDate.parse(item.date), LocalDate.parse(StoreTime.now().date)) }.getOrNull()
    val info = listOfNotNull(
        item.date.ifBlank { null },
        days?.let { if (it <= 0) "today" else if (it == 1L) "1 day" else "$it days" },
        money(item.amount - item.remaining - item.offset).takeIf { it > 0 }?.let { "${peso(it)} of ${peso(item.amount)} paid" },
        if (item.offset > 0) "${peso(item.offset)} cancelled out" else null,
    ).joinToString(", ")
    Surface(
        onClick = onClick, modifier = Modifier.fillMaxWidth().semantics { selected = on },
        shape = MaterialTheme.shapes.medium, color = if (on) YellowSoft else Color.White, contentColor = Ink,
    ) {
        Row(Modifier.heightIn(min = 60.dp).padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Checkbox(on, onCheckedChange = null, colors = CheckboxDefaults.colors(checkedColor = Green))
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(if (item.type == "Terminal") "Terminal sale" else item.type, style = MaterialTheme.typography.titleSmall)
                if (info.isNotEmpty()) Text(info, style = MaterialTheme.typography.bodySmall, color = Slate)
            }
            Text(peso(item.remaining), style = MaterialTheme.typography.titleMedium)
        }
    }
}
