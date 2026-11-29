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

    @Test fun `gcash flows match the sheet history`() {
        assertEquals(GcashFlows(305.0, -300.0), Gcash.flows(GcashType.CASH_IN, FeePaid.CASH_ON_TOP, 300.0, 5.0))
        assertEquals(GcashFlows(-1285.0, 1300.0), Gcash.flows(GcashType.CASH_OUT, FeePaid.DEDUCTED, 1300.0, 15.0))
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
