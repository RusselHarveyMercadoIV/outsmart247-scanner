package com.outsmart247.scanner.ui.common

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.SoundPool
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.annotation.RawRes
import androidx.compose.runtime.staticCompositionLocalOf
import com.outsmart247.scanner.R
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Vibration in ms, alternating on and off, starting with on; [strength] is 1-255 for each on. */
class Buzz(val ms: List<Long>, val strength: List<Int>) {
    val amplitudes get() = IntArray(ms.size) { if (it % 2 == 0) strength[it / 2] else 0 }
}

private val TWO_TAPS = Buzz(listOf(25, 60, 45), listOf(140, 255))
private val EVEN_TAPS = Buzz(listOf(40, 90, 40), listOf(200, 200))

/** Everything the app can answer with a sound, a vibration, or both. */
enum class Cue(@RawRes val sound: Int?, val buzz: Buzz) {
    /** Light: quantity and choices. */
    TICK(null, Buzz(listOf(20), listOf(110))),
    /** Any main button. */
    CLICK(null, Buzz(listOf(25), listOf(180))),
    SCAN(R.raw.sfx_scan, Buzz(listOf(45), listOf(220))),
    /** The barcode isn't in the sheet, or several products have it. */
    UNKNOWN(R.raw.sfx_new, EVEN_TAPS),
    MORE(R.raw.sfx_more, Buzz(listOf(20), listOf(110))),
    LESS(R.raw.sfx_less, Buzz(listOf(20), listOf(110))),
    REMOVED(R.raw.sfx_removed, Buzz(listOf(25), listOf(180))),
    SAVED(R.raw.sfx_saved, TWO_TAPS),
    SALE(R.raw.sfx_sale, TWO_TAPS),
    APPROVED(R.raw.sfx_approved, Buzz(listOf(20, 50, 20, 50, 55), listOf(110, 180, 255))),
    ERROR(R.raw.sfx_error, Buzz(listOf(70, 70, 70), listOf(255, 255))),
}

/** Plays cues. Sounds follow the media volume and stay off when the phone is on silent or vibrate. */
class Feedback(private val context: Context) {
    private val prefs = context.getSharedPreferences("feedback", Context.MODE_PRIVATE)
    private val audio = context.getSystemService(AudioManager::class.java)
    private val vibrator: Vibrator? =
        if (Build.VERSION.SDK_INT >= 31) context.getSystemService(VibratorManager::class.java)?.defaultVibrator
        else @Suppress("DEPRECATION") context.getSystemService(Vibrator::class.java)

    // Doesn't take audio focus, so music keeps playing.
    private val pool by lazy {
        SoundPool.Builder().setMaxStreams(3).setAudioAttributes(
            AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
        ).build()
    }
    private val loaded by lazy { Cue.entries.mapNotNull { it.sound }.distinct().associateWith { pool.load(context, it, 1) } }

    private val _sounds = MutableStateFlow(prefs.getBoolean("sounds", true))
    private val _vibration = MutableStateFlow(prefs.getBoolean("vibration", true))
    val sounds: StateFlow<Boolean> = _sounds
    val vibration: StateFlow<Boolean> = _vibration

    /** Off while the app isn't on screen, so late results don't make noise in someone's pocket. */
    var active = false
        set(on) {
            field = on
            if (on) runCatching { loaded }
        }

    fun setSounds(on: Boolean) {
        _sounds.value = on
        prefs.edit().putBoolean("sounds", on).apply()
        if (on) play(Cue.SAVED)
    }

    fun setVibration(on: Boolean) {
        _vibration.value = on
        prefs.edit().putBoolean("vibration", on).apply()
        if (on) play(Cue.CLICK)
    }

    fun play(cue: Cue) {
        if (!active) return
        // Feedback is a nicety: whatever goes wrong here must never break a sale.
        if (_sounds.value) runCatching {
            if (audio.ringerMode == AudioManager.RINGER_MODE_NORMAL) {
                cue.sound?.let { loaded[it] }?.let { pool.play(it, 1f, 1f, 1, 0, 1f) }
            }
        }
        if (_vibration.value) runCatching {
            val b = cue.buzz
            vibrator?.vibrate(VibrationEffect.createWaveform(b.ms.toLongArray(), b.amplitudes, -1))
        }
    }
}

/** How shared components reach [Feedback.play]; silent in previews. */
val LocalFeedback = staticCompositionLocalOf<(Cue) -> Unit> { {} }
