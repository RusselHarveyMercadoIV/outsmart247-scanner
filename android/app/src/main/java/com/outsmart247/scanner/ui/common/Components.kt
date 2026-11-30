package com.outsmart247.scanner.ui.common

import com.outsmart247.scanner.domain.Cart
import android.app.Activity
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.outsmart247.scanner.data.local.ProductEntity
import com.outsmart247.scanner.ui.theme.Ink
import com.outsmart247.scanner.ui.theme.Mist
import com.outsmart247.scanner.ui.theme.Red
import com.outsmart247.scanner.ui.theme.Slate

fun ProductEntity.detail() = listOf(brand, size).filter { it.isNotBlank() }.joinToString(", ")

/** Top corners of the white panel that slides over the camera or a color header. */
val SheetShape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp)

/** White status bar icons on dark/colored screens, dark ones elsewhere. */
@Composable
fun SystemBars(lightIcons: Boolean) {
    val view = LocalView.current
    val activity = LocalContext.current as? Activity
    LaunchedEffect(lightIcons) {
        activity?.let { WindowCompat.getInsetsController(it.window, view).isAppearanceLightStatusBars = !lightIcons }
    }
}

@Composable
fun BigButton(
    text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, color: Color = Red,
    /** Called when tapped while not [enabled]; the button still looks disabled. */
    onBlocked: (() -> Unit)? = null,
) {
    val cue = LocalFeedback.current
    Button(
        { if (enabled) { cue(Cue.CLICK); onClick() } else onBlocked?.invoke() },
        modifier.heightIn(min = 68.dp), enabled = enabled || onBlocked != null, shape = MaterialTheme.shapes.large,
        colors = ButtonDefaults.buttonColors(
            containerColor = if (enabled) color else Color(0xFFE3E5E8), contentColor = if (enabled) Color.White else Slate,
            disabledContainerColor = Color(0xFFE3E5E8), disabledContentColor = Slate,
        ),
    ) { Text(text, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center) }
}

@Composable
fun CircleButton(
    icon: ImageVector, label: String, onClick: () -> Unit, modifier: Modifier = Modifier,
    color: Color = Mist, content: Color = Ink, size: Dp = 48.dp,
) {
    Surface(onClick = onClick, modifier = modifier.size(size), shape = CircleShape, color = color, contentColor = content) {
        Box(contentAlignment = Alignment.Center) { Icon(icon, contentDescription = label) }
    }
}

@Composable
fun BackButton(onBack: () -> Unit, color: Color = Mist, content: Color = Ink) =
    CircleButton(Icons.Filled.ChevronLeft, "Back", onBack, color = color, content = content)

/** Side-by-side choices where one is always on. */
@Composable
fun <T> Choices(
    options: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit, modifier: Modifier = Modifier,
    on: Color = Ink, onText: Color = Color.White, off: Color = Mist, offText: Color = Ink,
) {
    val cue = LocalFeedback.current
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { o ->
            val sel = o == selected
            Surface(
                onClick = { cue(Cue.TICK); onSelect(o) }, modifier = Modifier.weight(1f).semantics { this.selected = sel },
                shape = MaterialTheme.shapes.medium, color = if (sel) on else off, contentColor = if (sel) onText else offText,
            ) {
                Box(Modifier.heightIn(min = 56.dp).padding(horizontal = 4.dp), contentAlignment = Alignment.Center) {
                    Text(label(o), style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
                }
            }
        }
    }
}

@Composable
fun Stepper(qty: Int, what: String, onChange: (Int) -> Unit, big: Boolean = false, min: Int = 0, onTapNumber: (() -> Unit)? = null) {
    val cue = LocalFeedback.current
    fun change(to: Int) {
        if (to < min || to > Cart.MAX_QTY) return
        cue(if (to > qty) Cue.MORE else if (to == 0) Cue.REMOVED else Cue.LESS)
        onChange(to)
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        CircleButton(Icons.Filled.Remove, "One less $what", { change(qty - 1) }, size = if (big) 56.dp else 44.dp)
        val number: @Composable () -> Unit = {
            Text(
                "$qty", Modifier.widthIn(min = if (big) 64.dp else 32.dp).padding(vertical = 10.dp), textAlign = TextAlign.Center,
                style = if (big) MaterialTheme.typography.headlineLarge else MaterialTheme.typography.titleSmall,
            )
        }
        if (onTapNumber == null) number()
        else Surface(onClick = onTapNumber, color = Color.Transparent, shape = MaterialTheme.shapes.extraSmall) { number() }
        CircleButton(Icons.Filled.Add, "One more $what", { change(qty + 1) }, size = if (big) 56.dp else 44.dp)
    }
}

/** A large amount that shrinks as it gets longer, so it always fits on one line. */
@Composable
fun BigAmount(text: String, modifier: Modifier = Modifier, color: Color = Ink) =
    Text(text, modifier, style = amountStyle(text.length), color = color, maxLines = 1, softWrap = false)

@Composable
private fun amountStyle(length: Int): TextStyle {
    val size = when { length <= 4 -> 104; length <= 6 -> 80; length <= 8 -> 60; else -> 46 }
    return MaterialTheme.typography.displayLarge.copy(
        fontSize = size.sp, lineHeight = (size + 4).sp, letterSpacing = (-size / 26f).sp,
    )
}

/** Borderless amount input. */
@Composable
fun AmountInput(value: String, onChange: (String) -> Unit, label: String, color: Color, modifier: Modifier = Modifier) {
    val style = amountStyle(maxOf(value.length + 1, 5)).copy(color = color)
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("₱", style = style)
        BasicTextField(
            value = value, onValueChange = { if (it.length <= 10) onChange(it) }, singleLine = true, textStyle = style,
            cursorBrush = SolidColor(color), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            modifier = Modifier.weight(1f).padding(start = 4.dp).semantics { contentDescription = label },
        )
    }
}

@Composable
fun SearchField(value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().heightIn(min = 60.dp).clip(CircleShape).background(Mist).padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(Icons.Filled.Search, contentDescription = null, tint = Ink)
        BasicTextField(
            value = value, onValueChange = onChange, singleLine = true, cursorBrush = SolidColor(Red),
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = Ink),
            modifier = Modifier.weight(1f).padding(vertical = 16.dp).semantics { contentDescription = "Search products" },
            decorationBox = { field ->
                Box(contentAlignment = Alignment.CenterStart) {
                    if (value.isEmpty()) Text("Product, brand or category", style = MaterialTheme.typography.bodyLarge, color = Slate, maxLines = 1)
                    field()
                }
            },
        )
    }
}

/** Four rounded corner marks around where the barcode should go. */
@Composable
fun ScanFrame(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = 5.dp.toPx()
        val path = Path().apply {
            addRoundRect(RoundRect(w / 2, w / 2, size.width - w / 2, size.height - w / 2, CornerRadius(20.dp.toPx())))
        }
        val arm = 44.dp.toPx().coerceAtMost(size.height / 2.6f)
        listOf(
            Offset.Zero, Offset(size.width - arm, 0f), Offset(0f, size.height - arm), Offset(size.width - arm, size.height - arm),
        ).forEach { o ->
            drawContext.canvas.save()
            drawContext.canvas.clipRect(o.x, o.y, o.x + arm, o.y + arm)
            drawPath(path, color, style = Stroke(w, cap = StrokeCap.Round))
            drawContext.canvas.restore()
        }
    }
}

@Composable
fun Dot(color: Color) = Box(Modifier.size(9.dp).clip(CircleShape).background(color))
