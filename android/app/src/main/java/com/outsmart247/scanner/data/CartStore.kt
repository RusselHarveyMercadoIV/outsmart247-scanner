package com.outsmart247.scanner.data

import android.content.Context
import com.outsmart247.scanner.data.local.ProductEntity
import com.outsmart247.scanner.data.remote.SaleItem
import com.outsmart247.scanner.data.remote.SaleRequest
import com.outsmart247.scanner.data.remote.TerminalSaleRequest
import com.outsmart247.scanner.domain.Cart
import com.outsmart247.scanner.domain.CartLine
import com.outsmart247.scanner.domain.HeldSale
import com.outsmart247.scanner.domain.Terminal
import com.outsmart247.scanner.domain.hold
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Date and time in the store's time zone, formatted for the backend. */
data class StoreTime(val date: String, val time: String) {
    companion object {
        fun now(): StoreTime {
            val t = LocalDateTime.now(ZoneId.of("Asia/Manila"))
            return StoreTime(
                t.toLocalDate().format(DateTimeFormatter.ISO_LOCAL_DATE),
                t.toLocalTime().format(DateTimeFormatter.ofPattern("HH:mm:ss", java.util.Locale.ROOT)),
            )
        }
    }
}

private fun saleItem(l: CartLine) = SaleItem(l.product, l.brand, l.size, l.qty.toDouble(), l.price, l.category, l.row)

/** The sale being rung up. Saved on every change so it survives the app being closed. Main thread only. */
class CartStore(context: Context, private val outbox: OutboxRepository) {
    private val prefs = context.getSharedPreferences("cart", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }
    private var saving = false

    val cart = MutableStateFlow(
        prefs.getString("cart", null)?.let { runCatching { json.decodeFromString<Cart>(it) }.getOrNull() } ?: Cart()
    )

    /** Sales set aside to finish later, oldest first. */
    val held = MutableStateFlow(
        prefs.getString("held", null)?.let { text ->
            runCatching { json.decodeFromString<List<HeldSale>>(text) }
                .onFailure { prefs.edit().putString("held_unreadable", text).commit() } // keep it rather than overwrite it
                .getOrNull()
        }.orEmpty()
    )

    /** This sale is paid on the GCash terminal; every sale starts as cash. */
    val terminal = MutableStateFlow(false)

    /** A product without a price in the sheet, waiting for the cashier to enter one. */
    val needsPrice = MutableStateFlow<ProductEntity?>(null)

    fun add(p: ProductEntity) {
        val price = p.price
        if (price == null) needsPrice.value = p else add(p, price)
    }

    fun add(p: ProductEntity, price: Double) = add(CartLine(p.product, p.brand, p.size, price, 1, p.category, p.row))
    fun add(line: CartLine) = set(cart.value.add(line))
    fun setQty(line: CartLine, qty: Int) = set(cart.value.setQty(line, qty))
    fun clear() = set(Cart())

    /** Queues the sale for the sheet and empties the cart. Returns the recorded cart, or null if there was nothing to do. */
    suspend fun complete(cash: Double?): Cart? {
        val c = cart.value
        if (saving || c.lines.isEmpty()) return null
        require(cash == null || cash >= c.total) { "Cash is less than the total." }
        saving = true
        try {
            val t = StoreTime.now()
            outbox.enqueueSale(
                SaleRequest(c.saleId, t.date, t.time, cash, c.lines.map(::saleItem))
            )
            set(Cart())
            return c
        } finally {
            saving = false
        }
    }

    /** Same as [complete] for a sale approved on the GCash terminal for [charged]. Refused if the cart no longer adds up to it. */
    suspend fun completeTerminal(charged: Double, refNo: String): Cart? {
        val c = cart.value
        if (saving || c.lines.isEmpty()) return null
        require(charged == Terminal.charged(c.total)) { "The sale changed. Check the total." }
        saving = true
        try {
            val t = StoreTime.now()
            outbox.enqueueTerminalSale(
                TerminalSaleRequest(c.saleId, t.date, t.time, c.lines.map(::saleItem), charged, refNo)
            )
            set(Cart())
            return c
        } finally {
            saving = false
        }
    }

    /** Sets the current sale aside. False when there was nothing to save or it is being recorded right now. */
    fun hold(name: String): Boolean {
        val c = cart.value
        if (saving || c.lines.isEmpty()) return false
        store(Cart(), held.value.hold(c, name, System.currentTimeMillis()))
        return true
    }

    /** Continues a saved sale as [with] (the same sale, maybe repriced). An open sale is set aside first. */
    fun resume(sale: HeldSale, with: Cart = sale.cart): Boolean {
        if (saving || held.value.none { it.id == sale.id }) return false
        val open = cart.value
        val rest = held.value.filterNot { it.id == sale.id }
        needsPrice.value = null
        terminal.value = false
        store(with, rest.hold(open, open.name, System.currentTimeMillis()))
        return true
    }

    fun deleteHeld(sale: HeldSale) = store(cart.value, held.value.filterNot { it.id == sale.id })

    /** Both are written together, so a sale is never lost or in two places. */
    private fun store(c: Cart, h: List<HeldSale>) {
        prefs.edit().putString("cart", json.encodeToString(c)).putString("held", json.encodeToString(h)).commit()
        held.value = h
        cart.value = c
        if (c.lines.isEmpty()) terminal.value = false
    }

    private fun set(c: Cart) {
        cart.value = c
        if (c.lines.isEmpty()) terminal.value = false
        prefs.edit().putString("cart", json.encodeToString(c)).commit()
    }
}
