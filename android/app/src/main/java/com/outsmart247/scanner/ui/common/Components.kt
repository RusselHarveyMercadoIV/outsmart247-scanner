package com.outsmart247.scanner.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.outsmart247.scanner.data.local.ProductEntity
import com.outsmart247.scanner.domain.peso
import com.outsmart247.scanner.ui.theme.TagInk
import com.outsmart247.scanner.ui.theme.TagYellow

fun ProductEntity.detail() = listOf(brand, size).filter { it.isNotBlank() }.joinToString(", ")

/** A shelf price tag: what it is on top, what it costs below. */
@Composable
fun PriceTag(p: ProductEntity, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp, bottomStart = 20.dp, bottomEnd = 20.dp))
            .background(TagYellow)
    ) {
        Box(Modifier.fillMaxWidth().background(TagInk).padding(horizontal = 18.dp, vertical = 10.dp)) {
            Column {
                Text(p.product, style = MaterialTheme.typography.titleLarge, color = Color.White)
                if (p.detail().isNotBlank()) Text(p.detail(), style = MaterialTheme.typography.bodyMedium, color = Color(0xFFDCCBEF))
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (p.price == null) "No price" else peso(p.price),
                Modifier.weight(1f),
                style = if (p.price == null) MaterialTheme.typography.headlineLarge else MaterialTheme.typography.displayLarge,
                color = TagInk, maxLines = 1,
            )
            Column(Modifier.width(120.dp), horizontalAlignment = Alignment.End) {
                Text(p.category, style = MaterialTheme.typography.labelMedium, color = TagInk, maxLines = 2, overflow = TextOverflow.Ellipsis)
                p.qty?.let { Text("${it.toInt()} in stock", style = MaterialTheme.typography.labelMedium, color = TagInk) }
            }
        }
    }
}

/** Small yellow price chip for lists. */
@Composable
fun PriceChip(price: Double?, modifier: Modifier = Modifier) {
    if (price == null) {
        Text("No price", modifier, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }
    Box(modifier.clip(RoundedCornerShape(6.dp)).background(TagYellow).padding(horizontal = 10.dp, vertical = 4.dp)) {
        Text(peso(price), style = MaterialTheme.typography.titleMedium, color = TagInk)
    }
}

@Composable
fun BigButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    Button(onClick, modifier.heightIn(min = 60.dp), enabled = enabled, shape = MaterialTheme.shapes.medium) {
        Text(text, style = MaterialTheme.typography.titleLarge)
    }
}

/** White bar fixed to the bottom of a screen, holding its main action. */
@Composable
fun BottomBar(content: @Composable () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)) {
        Box(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 14.dp)) { content() }
    }
}

/** Two or more choices where one is always on. */
@Composable
fun <T> Segments(options: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.surfaceVariant).padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        options.forEach { o ->
            val on = o == selected
            Surface(
                selected = on, onClick = { onSelect(o) }, modifier = Modifier.weight(1f), shape = MaterialTheme.shapes.small,
                color = if (on) MaterialTheme.colorScheme.primary else Color.Transparent,
                contentColor = if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
            ) {
                Box(Modifier.heightIn(min = 48.dp).padding(horizontal = 6.dp), contentAlignment = Alignment.Center) {
                    Text(label(o), style = MaterialTheme.typography.labelLarge, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                }
            }
        }
    }
}

@Composable
fun Dot(color: Color) = Box(Modifier.size(8.dp).clip(CircleShape).background(color))
