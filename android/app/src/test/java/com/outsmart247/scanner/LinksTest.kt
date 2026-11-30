package com.outsmart247.scanner

import com.outsmart247.scanner.data.remote.ApiException
import com.outsmart247.scanner.data.remote.LinkBarcodeRequest
import com.outsmart247.scanner.data.remote.ProductDto
import com.outsmart247.scanner.data.withLinks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LinksTest {
    private val sheet = listOf(
        ProductDto("Snacks", 5, "Oreo", "Oreo", "Pack", barcodes = listOf("111")),
        ProductDto("Snacks", 6, "Oreo", "Oreo", "Piece"),
        ProductDto("Drinks", 5, "Oreo", "Oreo", "Piece"),
    )
    private fun link(row: Int, size: String, code: String, category: String = "Snacks") =
        LinkBarcodeRequest(category, row, "Oreo", "Oreo", size, code)
    private fun codes(vararg l: LinkBarcodeRequest) = withLinks(sheet, l.toList()).map { it.barcodes }

    @Test fun waitingLinkSurvivesASync() =
        assertEquals(listOf(listOf("111"), listOf("222"), emptyList()), codes(link(6, "Piece", "222")))

    @Test fun followsTheProductWhenItsRowMoved() =
        assertEquals(listOf(listOf("111"), listOf("222"), emptyList()), codes(link(5, "Piece", "222")))

    @Test fun isNotAddedTwiceOrToARenamedProduct() =
        assertEquals(sheet.map { it.barcodes }, codes(link(5, "Pack", "111"), link(5, "Box", "222")))

    @Test fun keepsEveryLinkOfAProduct() =
        assertEquals(listOf("111", "222", "333"), codes(link(5, "Pack", "222"), link(5, "Pack", "333"))[0])

    /** Otherwise a refused link would hold back every sale queued behind it. */
    @Test fun refusedLinkDoesNotBlockTheQueue() = assertTrue(ApiException("BARCODE_IN_USE", "").isPermanent)
}
