package com.outsmart247.scanner.domain

import kotlinx.serialization.Serializable

/** Rounds to centavos, like the backend. */
fun money(v: Double): Double = Math.round(v * 100) / 100.0

/** A typed amount ("1,250.50"), or null when it isn't a usable number. */
fun parseMoney(text: String): Double? {
    val t = text.replace(",", "").trim()
    if (!Regex("""\d{1,7}(\.\d{0,2})?|\.\d{1,2}""").matches(t)) return null
    return t.toDoubleOrNull()
}

/** Keeps free text from being read as a formula by the sheet. */
fun plainText(text: String): String = text.trim().trimStart('=', '+', ' ')

/** product/brand/size are written to the Sales tab verbatim (Sales Calc matches on them). */
@Serializable
data class CartLine(val product: String, val brand: String, val size: String, val price: Double, val qty: Int) {
    val total get() = money(price * qty)
    fun sameItem(o: CartLine) = product == o.product && brand == o.brand && size == o.size && price == o.price
}

/** [saleId] is fixed when the sale starts, so saving the same cart twice can't record it twice. */
@Serializable
data class Cart(val saleId: String = "", val lines: List<CartLine> = emptyList()) {
    val total get() = money(lines.sumOf { it.total })

    fun add(line: CartLine, newId: () -> String = { Ids.sale() }): Cart {
        val i = lines.indexOfFirst { it.sameItem(line) }
        val updated = if (i < 0) lines + line
        else lines.mapIndexed { n, l -> if (n == i) l.copy(qty = minOf(l.qty + line.qty, MAX_QTY)) else l }
        return Cart(saleId.ifEmpty(newId), updated)
    }

    /** Sets the quantity of a line; 0 removes it. */
    fun setQty(line: CartLine, qty: Int): Cart {
        val updated = lines.mapNotNull { if (!it.sameItem(line)) it else if (qty <= 0) null else it.copy(qty = minOf(qty, MAX_QTY)) }
        return if (updated.isEmpty()) Cart() else copy(lines = updated)
    }

    companion object { const val MAX_QTY = 9999 }
}
