package com.outsmart247.scanner.ui.checkout

import com.outsmart247.scanner.ui.common.Cue
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.outsmart247.scanner.AppContainer
import com.outsmart247.scanner.domain.money
import com.outsmart247.scanner.domain.parseMoney
import com.outsmart247.scanner.domain.peso
import com.outsmart247.scanner.ui.common.AmountInput
import com.outsmart247.scanner.ui.common.BackButton
import com.outsmart247.scanner.ui.common.BigAmount
import com.outsmart247.scanner.ui.common.BigButton
import com.outsmart247.scanner.ui.common.Choices
import com.outsmart247.scanner.ui.common.SystemBars
import com.outsmart247.scanner.ui.theme.Green
import com.outsmart247.scanner.ui.theme.Ink
import com.outsmart247.scanner.ui.theme.Mist
import com.outsmart247.scanner.ui.theme.Red
import com.outsmart247.scanner.ui.theme.RedDeep
import com.outsmart247.scanner.ui.theme.Slate
import com.outsmart247.scanner.ui.theme.Yellow
import kotlinx.coroutines.launch

private fun plain(v: Double) = if (v == Math.rint(v)) v.toLong().toString() else "%.2f".format(java.util.Locale.ROOT, v)

/** Cash and change, then the saved-sale confirmation. [onDone] returns to an empty sale. */
@Composable
fun PayScreen(container: AppContainer, onBack: () -> Unit, onDone: () -> Unit) {
    val cart by container.cart.cart.collectAsStateWithLifecycle()
    var text by rememberSaveable { mutableStateOf("") }
    var savedTotal by rememberSaveable { mutableStateOf<Double?>(null) }
    var savedCash by rememberSaveable { mutableStateOf<Double?>(null) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    val saved = savedTotal
    SystemBars(lightIcons = saved != null)
    if (saved != null) {
        BackHandler { onDone() }
        val cash = savedCash
        Column(
            Modifier.fillMaxSize().background(Green).statusBarsPadding().navigationBarsPadding().padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Spacer(Modifier.weight(1f))
            Text("Sale saved", style = MaterialTheme.typography.headlineLarge, color = Color.White)
            Text(if (cash != null) "Change" else "Total", style = MaterialTheme.typography.titleLarge, color = Color.White)
            BigAmount(peso(if (cash != null) money(cash - saved) else saved), color = Color.White)
            if (cash != null) {
                Text("${peso(cash)} cash for ${peso(saved)}", style = MaterialTheme.typography.bodyLarge, color = Color.White)
            }
            Spacer(Modifier.weight(1f))
            Choices(listOf("Next customer"), "Next customer", { it }, { onDone() }, on = Color.White, onText = Ink)
        }
        return
    }
    LaunchedEffect(Unit) { if (container.cart.cart.value.lines.isEmpty()) onBack() }

    val cash = parseMoney(text)
    val blank = text.isBlank()
    val short = cash != null && cash < cart.total
    val valid = blank || (cash != null && !short)

    Column(Modifier.fillMaxSize().background(Color.White).statusBarsPadding().navigationBarsPadding().imePadding()) {
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                BackButton(onBack)
                Text("Total", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                Text(peso(cart.total), style = MaterialTheme.typography.displaySmall)
            }
            Column(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.extraLarge).background(Mist).padding(horizontal = 22.dp, vertical = 14.dp)) {
                Text("Cash received", style = MaterialTheme.typography.labelLarge, color = Slate)
                AmountInput(text, { text = it }, "Cash received", Ink)
            }
            val exact = plain(cart.total)
            val quick = listOf("Exact" to exact) + listOf(100, 500, 1000).filter { it > cart.total }.map { "₱%,d".format(it) to "$it" }
            Choices(quick, quick.firstOrNull { it.second == text }, { it?.first.orEmpty() }, { it?.let { q -> text = q.second } }, on = Yellow, onText = Ink)
            Column(
                Modifier.fillMaxWidth().heightIn(min = 190.dp).clip(MaterialTheme.shapes.extraLarge)
                    .background(if (cash == null) Slate else if (short) RedDeep else Green).padding(24.dp),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    if (blank) "Change" else if (cash == null) "Enter a valid amount" else if (short) "Still short" else "Change",
                    style = MaterialTheme.typography.titleLarge, color = Color.White,
                )
                if (cash != null) BigAmount(peso(kotlin.math.abs(money(cash - cart.total))), color = Color.White)
                else if (blank) Text("Leave cash empty to save the sale without it.", style = MaterialTheme.typography.bodyLarge, color = Color.White)
            }
            error?.let { Text(it, color = RedDeep) }
        }
        BigButton(
            "Save sale",
            onClick = {
                if (!saving) {
                    saving = true
                    scope.launch {
                        runCatching { container.cart.complete(cash) }
                            .onSuccess { sale -> if (sale != null) { container.feedback.play(Cue.SALE); savedCash = cash; savedTotal = sale.total } }
                            .onFailure { container.feedback.play(Cue.ERROR); error = "Sale not saved: ${it.message}" }
                        saving = false
                    }
                }
            },
            enabled = valid && !saving && cart.lines.isNotEmpty(),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp),
            color = Red,
            onBlocked = if (!valid && !saving) ({ container.feedback.play(Cue.ERROR) }) else null,
        )
    }
}
