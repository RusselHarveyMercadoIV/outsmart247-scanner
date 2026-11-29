package com.outsmart247.scanner.data

import android.content.Context
import com.outsmart247.scanner.data.local.ProductEntity
import com.outsmart247.scanner.data.remote.SaleItem
import com.outsmart247.scanner.data.remote.SaleRequest
import com.outsmart247.scanner.domain.Cart
import com.outsmart247.scanner.domain.CartLine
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

/** The sale being rung up. Saved on every change so it survives the app being closed. Main thread only. */
class CartStore(context: Context, private val outbox: OutboxRepository) {
    private val prefs = context.getSharedPreferences("cart", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }
    private var saving = false

    val cart = MutableStateFlow(
        prefs.getString("cart", null)?.let { runCatching { json.decodeFromString<Cart>(it) }.getOrNull() } ?: Cart()
    )

    /** A product without a price in the sheet, waiting for the cashier to enter one. */
    val needsPrice = MutableStateFlow<ProductEntity?>(null)

    fun add(p: ProductEntity) {
        val price = p.price
        if (price == null) needsPrice.value = p else add(p, price)
    }

    fun add(p: ProductEntity, price: Double) = add(CartLine(p.product, p.brand, p.size, price, 1))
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
                SaleRequest(c.saleId, t.date, t.time, cash, c.lines.map { SaleItem(it.product, it.brand, it.size, it.qty.toDouble(), it.price) })
            )
            set(Cart())
            return c
        } finally {
            saving = false
        }
    }

    private fun set(c: Cart) {
        cart.value = c
        prefs.edit().putString("cart", json.encodeToString(c)).commit()
    }
}
