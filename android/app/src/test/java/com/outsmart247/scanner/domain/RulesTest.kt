package com.outsmart247.scanner.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class RulesTest {

    @Test fun `sale id matches the existing sheet format`() {
        // 2026-11-19 11:45:32 +08:00 → existing ID SMWN0C4GWRR2 starts with S + MWN0C4…
        val ms = 1795059932000L
        val id = Ids.sale(ms, Random(1))
        assertTrue(id, Regex("^S[0-9A-Z]{11}$").matches(id))
        assertTrue(id.startsWith("S" + ms.toString(36).uppercase()))
        assertTrue(id.startsWith("SMWN0C4"))
        assertTrue(Ids.gcash(ms).startsWith("G"))
    }

    @Test fun `gcash fee is 5 per started 500`() {
        val cases = mapOf(5.0 to 5.0, 120.0 to 5.0, 500.0 to 5.0, 501.0 to 10.0, 1300.0 to 15.0,
            1375.0 to 15.0, 2000.0 to 20.0, 2700.0 to 30.0, 2900.0 to 30.0, 0.0 to 0.0)
        cases.forEach { (amount, fee) -> assertEquals("amount $amount", fee, Gcash.suggestedFee(amount), 0.0) }
    }

    @Test fun `load charge`() {
        assertEquals(5.0, Load.charge(50.0, 1.0), 0.0)
        assertEquals(7.0, Load.charge(50.0, 0.0), 0.0)
        assertEquals(5.0, Load.charge(99.0, 1.0), 0.0)
        assertEquals(7.0, Load.charge(99.0, 0.0), 0.0)
        assertEquals(10.0, Load.charge(100.0, 0.0), 0.0)
        assertEquals(10.0, Load.charge(500.0, 1.0), 0.0)
    }

    @Test fun `gcash flows match the sheet history`() {
        assertEquals(GcashFlows(305.0, -300.0), Gcash.flows(GcashType.CASH_IN, FeePaid.CASH_ON_TOP, 300.0, 5.0))
        assertEquals(GcashFlows(-1285.0, 1300.0), Gcash.flows(GcashType.CASH_OUT, FeePaid.DEDUCTED, 1300.0, 15.0))
        assertEquals(GcashFlows(-495.0, 500.0), Gcash.flows(GcashType.CASH_OUT, FeePaid.CASH_ON_TOP, 500.0, 5.0))
        assertEquals(GcashFlows(-500.0, 505.0), Gcash.flows(GcashType.CASH_OUT, FeePaid.VIA_GCASH_ON_TOP, 500.0, 5.0))
    }

    @Test(expected = IllegalArgumentException::class)
    fun `unsupported gcash combination is rejected`() {
        Gcash.flows(GcashType.CASH_IN, FeePaid.DEDUCTED, 100.0, 5.0)
    }

    @Test fun `service prices with long surcharge`() {
        val p = ServicePrices()
        assertEquals(5.0, p.perPage(ServiceType.PRINT_BW, PaperSize.SHORT), 0.0)
        assertEquals(12.0, p.perPage(ServiceType.PRINT_COLOR, PaperSize.LONG), 0.0)
        assertEquals(5.0, p.perPage(ServiceType.PHOTOCOPY_BW, PaperSize.LONG), 0.0)
        assertEquals(7.0, p.perPage(ServiceType.PHOTOCOPY_COLOR, PaperSize.LONG), 0.0)
        assertEquals(ServiceLine("Print B&W", "Service", "Long, per page"), serviceLine(ServiceType.PRINT_BW, PaperSize.LONG))
    }

    @Test fun `search key ignores spaces dashes and case`() {
        assertTrue(searchKey("V-Cut Spicy BBQ").contains(searchKey("vcut")))
        assertTrue(searchKey("Cream-O Vanilla").contains(searchKey("creamo")))
    }

    @Test fun `barcode normalization`() {
        assertEquals("4800016022265", normalizeBarcode(" 4800016022265\n"))
        assertEquals("ABC123", normalizeBarcode("abc-123"))
    }

    @Test fun `only product barcodes can be linked`() {
        assertEquals("4800016022265", linkableBarcode("4800016022265"))
        assertEquals(null, linkableBarcode("https://example.com/promo"))
        assertEquals(null, linkableBarcode("12"))
        assertEquals(null, linkableBarcode("ñ—"))
    }

    @Test fun `cart merges lines and keeps one sale id`() {
        val a = CartLine("Coke", "Coca-Cola", "290ml", 20.0, 1)
        var c = Cart().add(a) { "S1" }.add(a) { "S2" }.add(a.copy(size = "1L", price = 45.5)) { "S3" }
        assertEquals("S1", c.saleId)
        assertEquals(listOf(2, 1), c.lines.map { it.qty })
        assertEquals(85.5, c.total, 0.0)
        c = c.setQty(a, 0)
        assertEquals(45.5, c.total, 0.0)
        assertEquals(Cart(), c.setQty(c.lines[0], 0))
        assertEquals(0.3, Cart(lines = listOf(a.copy(price = 0.1, qty = 3))).total, 0.0)
    }

    @Test fun `saving a sale for later`() {
        val a = CartLine("Coke", "Coca-Cola", "290ml", 20.0, 2)
        val c1 = Cart().add(a) { "S1" }
        var held = emptyList<HeldSale>().hold(c1, " ", 1).hold(Cart("S2", listOf(a)), "Ate Liza", 2).hold(Cart(), "", 3)
        assertEquals(listOf("Customer 1", "Ate Liza"), held.map { it.cart.name })
        held = held.hold(Cart("S3", listOf(a)), "", 4)
        assertEquals("Customer 2", held.last().cart.name)
        // a continued sale keeps its ID and name when items are added, and is never saved twice
        val more = held[1].cart.add(a.copy(product = "Sprite"))
        assertEquals("S2" to "Ate Liza", more.saleId to more.name)
        held = held.hold(more, more.name, 5)
        assertEquals(listOf("S1", "S3", "S2"), held.map { it.id })
    }

    @Test fun `new prices on a saved sale`() {
        val old = CartLine("Coke", "Coca-Cola", "290ml", 20.0, 2)
        val cart = Cart("S1", listOf(old, old.copy(price = 22.0, qty = 1)), "Ate Liza")
        assertEquals(Cart("S1", listOf(old.copy(price = 22.0, qty = 3)), "Ate Liza"), cart.reprice(listOf(PriceChange(old, 22.0))))
        assertEquals(cart, cart.reprice(emptyList()))
    }

    @Test fun `typed amounts`() {
        assertEquals(1250.5, parseMoney("1,250.50")!!, 0.0)
        listOf("", "abc", "-5", "1.234", "NaN", "1e5").forEach { assertEquals(it, null, parseMoney(it)) }
        assertEquals("SUM(A1)", plainText(" =SUM(A1)"))
    }

    @Test fun `terminal fee covers 3 percent of what is charged`() {
        mapOf(0.0 to 0.0, 10.0 to 1.0, 32.33 to 1.0, 33.0 to 2.0, 65.0 to 3.0, 97.0 to 3.0, 1000.0 to 31.0)
            .forEach { (total, fee) -> assertEquals("total $total", fee, Terminal.fee(total), 0.0) }
        for (c in 1..300000) {
            val total = c / 100.0
            val fee = Math.round(Terminal.fee(total) * 100)
            assertTrue("total $total", fee * 100 >= 3 * (c + fee)) // never short
            assertTrue("total $total", (fee - 100) * 100 < 3 * (c + fee - 100)) // a peso less would be
        }
    }

    @Test fun `settling one or both directions`() {
        val a = SettleItem("A", "Cash-out", "", HOLDER_PAID_STORE, 800.0, 500.0)
        val b = SettleItem("B", "Terminal", "", HOLDER_PAID_STORE, 65.0, 65.0)
        val x = SettleItem("X", "Cash-in", "", STORE_PAID_HOLDER, 300.0, 300.0)
        fun lines(items: List<SettleItem>, cash: Double) = Settlement.lines(items, cash)?.map { it.id to it.amount }
        assertEquals(listOf("A" to 500.0, "B" to 65.0), lines(listOf(a, b), 565.0))
        assertEquals(listOf("A" to 500.0, "B" to 10.0), lines(listOf(a, b), 510.0))
        assertEquals(265.0, Settlement.net(listOf(a, b, x)), 0.0)
        assertEquals(listOf("A" to 500.0, "B" to 65.0, "X" to 300.0), lines(listOf(a, b, x), 265.0))
        assertEquals(listOf("A" to 400.0, "X" to 300.0), lines(listOf(a, b, x), 100.0))
        assertEquals(listOf("X" to 50.0), lines(listOf(x), 50.0))
        assertEquals(listOf("B" to 65.0, "X" to 165.0), lines(listOf(b, x), 100.0))
        val y = x.copy(remaining = 65.0)
        assertEquals(listOf("B" to 65.0, "X" to 65.0), lines(listOf(b, y), 0.0))
        assertEquals(null, lines(listOf(a), 501.0))
        assertEquals(null, lines(listOf(a), 0.0))
        assertEquals(null, lines(emptyList(), 0.0))
    }

    @Test fun `the two sides cancel out oldest first`() {
        fun i(id: String, left: Double, toStore: Boolean = true) =
            SettleItem(id, "", "", if (toStore) HOLDER_PAID_STORE else STORE_PAID_HOLDER, left, left)
        // the store's real pending amounts on Nov 30
        val real = listOf(i("E", 2000.0), i("A", 505.0), i("x", 5.0, false), i("B", 500.0), i("C", 505.0), i("y", 2000.0, false),
            i("D", 970.0), i("z", 150.0, false), i("w", 500.0, false), i("F", 1420.0))
        val open = Settlement.netted(real)
        assertEquals(listOf("B" to 350.0, "C" to 505.0, "D" to 970.0, "F" to 1420.0), open.map { it.id to it.remaining })
        assertEquals(150.0, open[0].offset, 0.0)
        assertEquals(3245.0, Settlement.net(open), 0.0)
        // paying B's difference leaves the rest exactly as it was
        assertEquals(open.drop(1), Settlement.netted(real.map { if (it.id == "B") it.copy(remaining = 150.0) else it }))
        // the store can be the one that owes, or nobody
        assertEquals(listOf("x" to 200.0), Settlement.netted(listOf(i("A", 300.0), i("x", 500.0, false))).map { it.id to it.remaining })
        assertEquals(emptyList<SettleItem>(), Settlement.netted(listOf(i("A", 300.0), i("x", 300.0, false))))
    }

    @Test fun `peso formatting`() {
        assertEquals("₱15", peso(15.0))
        assertEquals("₱1,285", peso(1285.0))
        assertEquals("−₱500", peso(-500.0))
        assertEquals("₱7.64", peso(7.64))
    }

    @Test fun `upc and ean variants`() {
        assertEquals(listOf("731126102087", "0731126102087"), barcodeVariants("731126102087"))
        assertEquals(listOf("0731126102087", "731126102087"), barcodeVariants("0731126102087"))
        assertEquals(listOf("4800016022265"), barcodeVariants("4800016022265"))
        assertEquals(listOf("3311173"), barcodeVariants("3311173"))
    }
}
