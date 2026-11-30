package com.outsmart247.scanner.ui.checkout

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import com.outsmart247.scanner.domain.Cart
import com.outsmart247.scanner.domain.CartLine
import com.outsmart247.scanner.domain.PaperSize
import com.outsmart247.scanner.domain.ServicePrices
import com.outsmart247.scanner.domain.ServiceType
import com.outsmart247.scanner.domain.peso
import com.outsmart247.scanner.domain.serviceLine
import com.outsmart247.scanner.ui.common.BackButton
import com.outsmart247.scanner.ui.common.BigAmount
import com.outsmart247.scanner.ui.common.BigButton
import com.outsmart247.scanner.ui.common.Choices
import com.outsmart247.scanner.ui.common.SheetShape
import com.outsmart247.scanner.ui.common.Stepper
import com.outsmart247.scanner.ui.theme.Yellow

@Composable
fun PrintScreen(onBack: () -> Unit, onAdd: (CartLine) -> Unit) {
    var copying by rememberSaveable { mutableStateOf(false) }
    var color by rememberSaveable { mutableStateOf(false) }
    var size by rememberSaveable { mutableStateOf(PaperSize.SHORT) }
    var pages by rememberSaveable { mutableStateOf(1) }
    var typing by remember { mutableStateOf(false) }
    val type = when {
        copying -> if (color) ServiceType.PHOTOCOPY_COLOR else ServiceType.PHOTOCOPY_BW
        else -> if (color) ServiceType.PRINT_COLOR else ServiceType.PRINT_BW
    }
    val price = ServicePrices().perPage(type, size)

    Column(Modifier.fillMaxSize().background(Yellow)) {
        Column(Modifier.weight(1f).statusBarsPadding().padding(horizontal = 24.dp, vertical = 8.dp)) {
            BackButton(onBack, color = Color.White)
            Spacer(Modifier.weight(1f))
            Text(if (copying) "Photocopy" else "Print", style = MaterialTheme.typography.titleLarge)
            BigAmount(peso(price * pages))
            Text("${peso(price)} per page", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(bottom = 16.dp))
        }
        Column(
            Modifier.fillMaxWidth().heightIn(max = (LocalConfiguration.current.screenHeightDp * 0.64f).dp).clip(SheetShape).background(Color.White)
                .verticalScroll(rememberScrollState()).navigationBarsPadding().padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Choices(listOf(false, true), copying, { if (it) "Photocopy" else "Print" }, { copying = it })
            Choices(listOf(false, true), color, { if (it) "Color" else "B&W" }, { color = it })
            Choices(PaperSize.entries, size, { it.label }, { size = it })
            Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Pages", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                Stepper(pages, "page", { pages = it.coerceIn(1, Cart.MAX_QTY) }, big = true, min = 1, onTapNumber = { typing = true })
            }
            BigButton("Add to sale", modifier = Modifier.fillMaxWidth(), onClick = {
                val line = serviceLine(type, size)
                onAdd(CartLine(line.product, line.brand, line.size, price, pages))
            })
        }
    }
    if (typing) NumberDialog("Pages", "How many pages?", "Pages", "$pages", decimal = false, action = "Set", onDismiss = { typing = false }) {
        pages = it.toInt().coerceAtLeast(1)
        typing = false
    }
}
