package com.outsmart247.scanner.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScanningTest {
    private val a = "4800086044365"
    private val b = "4801981127191"

    @Test fun `check digits`() {
        listOf(a, b, "748485100418", "0748485100418", "014285003656", "96385074").forEach { assertTrue(it, validRetailCode(it)) }
        listOf("4800086044366", "4800086044356", "48000860", "", "ABC", "00000000", "480008604436").forEach { assertFalse(it, validRetailCode(it)) }
        assertTrue(validRetailCode("04252614", upcE = true)) // 042100005264
        assertFalse(validRetailCode("04252615", upcE = true))
    }

    @Test fun `needs three reads in a row and fires once while in view`() {
        val g = ScanGate()
        assertNull(g.offer(a, 0)); assertNull(g.offer(a, 100))
        assertEquals(a, g.offer(a, 200))
        for (t in 300L..5000L step 100) assertNull(g.offer(a, t))
    }

    @Test fun `stray reads change nothing`() {
        val g = ScanGate()
        g.offer(a, 0); g.offer(b, 100); g.offer(a, 200)
        assertNull(g.offer(a, 300)); assertEquals(a, g.offer(a, 400))
        for (t in 500L..5000L step 100) assertNull(g.offer(if (t % 300 == 0L) b else a, t))
    }

    @Test fun `steady new code replaces it, and the same code counts again after leaving view`() {
        val g = ScanGate()
        repeat(3) { g.offer(a, it * 100L) }
        g.offer(b, 300); g.offer(b, 400); assertEquals(b, g.offer(b, 500))
        assertNull(g.offer(b, 2100)); assertNull(g.offer(b, 2200)); assertEquals(b, g.offer(b, 2300))
    }

    @Test fun `far apart reads and UPC forms`() {
        val g = ScanGate()
        g.offer(a, 0); g.offer(a, 700); assertNull(g.offer(a, 1400))
        val u = ScanGate()
        u.offer("748485100418", 0); u.offer("0748485100418", 100)
        assertEquals("748485100418", u.offer("748485100418", 200))
    }

    @Test fun `image center and crop map to the view`() {
        val (x, y) = imageToView(480f, 640f, 960, 1280, 1000, 500)
        assertEquals(500f, x, 0.01f); assertEquals(250f, y, 0.01f)
        assertEquals(0f, imageToView(0f, 640f, 960, 1280, 960, 500).first, 0.01f)
        assertTrue(imageToView(480f, 0f, 960, 1280, 960, 500).second < 0f)
    }
}
