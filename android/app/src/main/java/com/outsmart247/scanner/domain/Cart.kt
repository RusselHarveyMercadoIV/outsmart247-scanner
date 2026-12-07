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

/**
 * product/brand/size are written to the Sales tab verbatim (Sales Calc matches on them). [category] and [row] say where
 * its stock is; empty for services.
 */
@Serializable
data class CartLine(
    val product: String, val brand: String, val size: String, val price: Double, val qty: Int,
    val category: String = "", val row: Int = 0,
) {
    val total get() = money(price * qty)
    fun sameItem(o: CartLine) = product == o.product && brand == o.brand && size == o.size && price == o.price
}

/** [saleId] is fixed when the sale starts, so saving the same cart twice can't record it twice. */
@Serializable
data class Cart(val saleId: String = "", val lines: List<CartLine> = emptyList(), val name: String = "") {
    val itemCount get() = lines.sumOf { it.qty }
    val total get() = money(lines.sumOf { it.total })

    fun add(line: CartLine, newId: () -> String = { Ids.sale() }): Cart {
        val i = lines.indexOfFirst { it.sameItem(line) }
        val updated = if (i < 0) lines + line
        else lines.mapIndexed { n, l -> if (n == i) l.copy(qty = minOf(l.qty + line.qty, MAX_QTY)) else l }
        return copy(saleId = saleId.ifEmpty(newId), lines = updated)
    }

    /** Sets the quantity of a line; 0 removes it. */
    fun setQty(line: CartLine, qty: Int): Cart {
        val updated = lines.mapNotNull { if (!it.sameItem(line)) it else if (qty <= 0) null else it.copy(qty = minOf(qty, MAX_QTY)) }
        return if (updated.isEmpty()) Cart() else copy(lines = updated)
    }

    /** The same sale with new unit prices; lines that become identical are merged. */
    fun reprice(changes: List<PriceChange>): Cart =
        lines.fold(copy(lines = emptyList())) { c, l -> c.add(l.copy(price = changes.firstOrNull { it.line == l }?.price ?: l.price)) }

    companion object { const val MAX_QTY = 9999 }
}

data class PriceChange(val line: CartLine, val price: Double)

/** A sale set aside to finish later. Only on this phone; nothing reaches the sheet until it is paid. */
@Serializable
data class HeldSale(val cart: Cart, val savedAt: Long) {
    val id get() = cart.saleId
}

/** Sets [cart] aside. Without a name it becomes "Customer 1", "Customer 2"… */
fun List<HeldSale>.hold(cart: Cart, name: String, now: Long): List<HeldSale> {
    if (cart.lines.isEmpty()) return this
    val taken = map { it.cart.name }.toSet()
    val named = name.trim().ifEmpty { generateSequence(1) { it + 1 }.map { "Customer $it" }.first { it !in taken } }
    return filterNot { it.id == cart.saleId } + HeldSale(cart.copy(name = named), now)
}
