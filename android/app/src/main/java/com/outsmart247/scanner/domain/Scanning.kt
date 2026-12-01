package com.outsmart247.scanner.domain

import kotlin.math.hypot
import kotlin.math.max

/** Whether the last digit of an EAN-13, EAN-8, UPC-A or UPC-E code is right; misread codes almost always fail this. */
fun validRetailCode(code: String, upcE: Boolean = false): Boolean {
    if (code.any { it !in '0'..'9' }) return false
    val full = if (upcE && code.length == 8) expandUpcE(code) ?: return false else code
    if (full.length !in listOf(8, 12, 13) || full.all { it == '0' }) return false
    val sum = full.dropLast(1).reversed().mapIndexed { i, c -> (c - '0') * if (i % 2 == 0) 3 else 1 }.sum()
    return (10 - sum % 10) % 10 == full.last() - '0'
}

/** The UPC-A code that an 8-digit UPC-E code is short for. Its check digit belongs to the long form. */
private fun expandUpcE(code: String): String? {
    if (code[0] !in '0'..'1') return null
    val d = code.substring(1, 7)
    val body = when (d[5]) {
        '0', '1', '2' -> d.substring(0, 2) + d[5] + "0000" + d.substring(2, 5)
        '3' -> d.substring(0, 3) + "00000" + d.substring(3, 5)
        '4' -> d.substring(0, 4) + "00000" + d[4]
        else -> d.substring(0, 5) + "0000" + d[5]
    }
    return "${code[0]}$body${code[7]}"
}

/**
 * Turns noisy camera reads into scans. A code counts once it was read [needed] times in a row, and counts again only
 * after [repeatMs] without a read of any code, or after another code was scanned.
 */
class ScanGate(private val needed: Int = 3, private val repeatMs: Long = 1500, private val gapMs: Long = 600) {
    private var accepted = ""
    private var candidate = ""
    private var count = 0
    private var lastAt = Long.MIN_VALUE / 2

    /** The code, when this read makes it a scan. */
    fun offer(code: String, now: Long): String? {
        val key = if (code.length == 13) code.removePrefix("0") else code // UPC-A and EAN-13 forms are one barcode
        val away = now - lastAt
        lastAt = now
        if (away > repeatMs) accepted = ""
        if (key == candidate && away <= gapMs) count++ else { candidate = key; count = 1 }
        if (key == accepted || count < needed) return null
        accepted = key
        return code
    }
}

data class Area(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    fun contains(x: Float, y: Float) = x in left..right && y in top..bottom
    fun distance(x: Float, y: Float) = hypot(x - (left + right) / 2, y - (top + bottom) / 2)
}

/** Where a point of the upright camera image shows in a view that the image fills, centered and cropped. */
fun imageToView(x: Float, y: Float, imageW: Int, imageH: Int, viewW: Int, viewH: Int): Pair<Float, Float> {
    val scale = max(viewW.toFloat() / imageW, viewH.toFloat() / imageH)
    return (x * scale + (viewW - imageW * scale) / 2) to (y * scale + (viewH - imageH * scale) / 2)
}
