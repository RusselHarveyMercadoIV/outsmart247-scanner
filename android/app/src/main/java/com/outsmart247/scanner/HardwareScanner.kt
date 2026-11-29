package com.outsmart247.scanner

import android.view.KeyEvent
import kotlinx.coroutines.flow.MutableSharedFlow

/** Collects barcodes typed by a Bluetooth/USB scanner, which acts as a keyboard that ends each code with Enter. */
class HardwareScanner {
    val codes = MutableSharedFlow<String>(extraBufferCapacity = 8)
    private val buffer = StringBuilder()
    private var lastAt = 0L

    /** Returns true when the key was consumed. Don't call while a text field is being edited. */
    fun onKey(e: KeyEvent): Boolean {
        val enter = e.keyCode == KeyEvent.KEYCODE_ENTER || e.keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER
        val ch = e.unicodeChar
        if (!enter && ch <= 32) return false
        if (e.eventTime - lastAt > 200) buffer.clear() // scanners type much faster than people
        if (enter) {
            if (e.action == KeyEvent.ACTION_DOWN && buffer.length >= 4) {
                codes.tryEmit(buffer.toString())
                buffer.clear()
                return true
            }
            return false
        }
        if (e.action == KeyEvent.ACTION_DOWN) {
            lastAt = e.eventTime
            if (buffer.length < 64) buffer.append(ch.toChar())
        }
        return true
    }
}
