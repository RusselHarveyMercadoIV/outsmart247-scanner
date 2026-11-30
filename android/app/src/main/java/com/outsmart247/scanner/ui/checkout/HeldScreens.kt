package com.outsmart247.scanner.ui.checkout

import android.text.format.DateUtils
import androidx.activity.compose.BackHandler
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
import com.outsmart247.scanner.domain.*
import com.outsmart247.scanner.ui.common.*
import com.outsmart247.scanner.ui.theme.*
import kotlinx.coroutines.launch
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.ui.text.style.TextDecoration

private fun count(n: Int) = if (n == 1) "1 item" else "$n items"

/** Name the sale and set it aside. */
@Composable
fun HoldScreen(container: AppContainer, onBack: () -> Unit) {
    val cart by container.cart.cart.collectAsStateWithLifecycle()
    var name by rememberSaveable { mutableStateOf(container.cart.cart.value.name) }
    LaunchedEffect(Unit) { if (container.cart.cart.value.lines.isEmpty()) onBack() }
    Column(Modifier.fillMaxSize().background(Yellow).statusBarsPadding().imePadding()) {
        Column(Modifier.weight(1f).padding(horizontal = 24.dp, vertical = 8.dp)) {
            BackButton(onBack, color = Color.White)
            Spacer(Modifier.weight(1f))
            Text("Save for later", style = MaterialTheme.typography.titleLarge)
            BigAmount(peso(cart.total))
            Text(count(cart.itemCount), style = MaterialTheme.typography.bodyLarge)
            Spacer(Modifier.height(16.dp))
        }
        Column(
            Modifier.fillMaxWidth().clip(SheetShape).background(Color.White).navigationBarsPadding().padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            OutlinedTextField(
                value = name, onValueChange = { name = it.take(40) }, label = { Text("Who or what is it for? (optional)") },
                singleLine = true, modifier = Modifier.fillMaxWidth(),
            )
            Text("Not a sale yet. Nothing goes to your sheet until it is paid.", style = MaterialTheme.typography.bodyMedium, color = Slate)
            BigButton(
                "Save", onClick = { if (container.cart.hold(name)) { container.feedback.play(Cue.SAVED); onBack() } },
                modifier = Modifier.fillMaxWidth(), enabled = cart.lines.isNotEmpty(),
            )
        }
    }
}

/** Sales set aside on this phone. [onBack] returns to the sale screen. */
@Composable
fun HeldScreen(container: AppContainer, onBack: () -> Unit) {
    val held by container.cart.held.collectAsStateWithLifecycle()
    var deleting by remember { mutableStateOf<HeldSale?>(null) }
    var changed by remember { mutableStateOf<Pair<HeldSale, List<PriceChange>>?>(null) }
    var opening by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    fun finish(sale: HeldSale, with: Cart) {
        if (container.cart.resume(sale, with)) container.feedback.play(Cue.SAVED)
        onBack()
    }

    changed?.let { (sale, changes) ->
        BackHandler { changed = null }
        val repriced = sale.cart.reprice(changes)
        Column(Modifier.fillMaxSize().background(Color.White).statusBarsPadding().navigationBarsPadding().padding(horizontal = 24.dp, vertical = 8.dp)) {
            BackButton({ changed = null })
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(vertical = 18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(if (changes.size == 1) "A price changed" else "${changes.size} prices changed", style = MaterialTheme.typography.headlineLarge)
                Text("Since ${sale.cart.name} was saved", style = MaterialTheme.typography.bodyLarge, color = Slate)
                changes.forEach { c ->
                    Column(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.extraLarge).background(YellowSoft).padding(22.dp)) {
                        Text(c.line.product, style = MaterialTheme.typography.titleLarge)
                        if (c.line.size.isNotBlank()) Text(c.line.size, style = MaterialTheme.typography.bodyMedium, color = Slate)
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                            Text(peso(c.line.price), style = MaterialTheme.typography.titleLarge.copy(textDecoration = TextDecoration.LineThrough), color = Slate)
                            Text(peso(c.price), style = MaterialTheme.typography.displaySmall)
                        }
                    }
                }
            }
            BigButton("Use new price, ${peso(repriced.total)}", { finish(sale, repriced) }, Modifier.fillMaxWidth())
            TextButton({ finish(sale, sale.cart) }, Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
                Text("Keep saved price, ${peso(sale.cart.total)}", color = Ink)
            }
        }
        return
    }

    Column(Modifier.fillMaxSize().background(Color.White).statusBarsPadding().navigationBarsPadding()) {
        Column(Modifier.padding(horizontal = 24.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            BackButton(onBack)
            Text("Saved sales", style = MaterialTheme.typography.headlineLarge)
        }
        LazyColumn(
            Modifier.fillMaxWidth().weight(1f), contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (held.isEmpty()) item { Text("No saved sales.", Modifier.padding(8.dp), style = MaterialTheme.typography.bodyLarge, color = Slate) }
            items(held.reversed(), key = { it.id }) { sale ->
                Column(
                    Modifier.fillMaxWidth().clip(MaterialTheme.shapes.extraLarge)
                        .background(if (DateUtils.isToday(sale.savedAt)) Mist else YellowSoft).padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Column(Modifier.weight(1f)) {
                            Text(sale.cart.name, style = MaterialTheme.typography.titleMedium)
                            Text(
                                "${count(sale.cart.itemCount)}, " + DateUtils.getRelativeTimeSpanString(sale.savedAt, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS),
                                style = MaterialTheme.typography.bodySmall, color = Slate,
                            )
                        }
                        Text(peso(sale.cart.total), style = MaterialTheme.typography.titleLarge)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        BigButton(
                            "Continue sale",
                            onClick = {
                                if (!opening) {
                                    opening = true
                                    scope.launch {
                                        val changes = runCatching { container.products.priceChanges(sale.cart) }.getOrDefault(emptyList())
                                        opening = false
                                        if (changes.isEmpty()) finish(sale, sale.cart) else changed = sale to changes
                                    }
                                }
                            },
                            modifier = Modifier.weight(1f), enabled = !opening,
                        )
                        CircleButton(Icons.Outlined.Delete, "Delete ${sale.cart.name}", { deleting = sale }, color = Color.White, size = 56.dp)
                    }
                }
            }
        }
    }

    deleting?.let { sale ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Delete ${sale.cart.name}?") },
            text = { Text("Its items will be lost. Nothing is recorded as sold.") },
            confirmButton = { Button({ deleting = null; container.cart.deleteHeld(sale); container.feedback.play(Cue.REMOVED) }) { Text("Delete") } },
            dismissButton = { TextButton({ deleting = null }) { Text("Keep") } },
        )
    }
}
