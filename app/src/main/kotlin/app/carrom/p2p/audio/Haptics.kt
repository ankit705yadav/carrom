package app.carrom.p2p.audio

import android.content.Context
import android.media.AudioAttributes
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

/**
 * What the hand feels: the striker leaving the finger, a coin of your own
 * going down, a foul, your turn. Short enough to be felt and not heard, and
 * marked as touch feedback, so a phone told to keep still keeps still.
 */
class Haptics(context: Context, private val wanted: () -> Boolean = { true }) {
    private val vibrator: Vibrator? = run {
        val found = if (Build.VERSION.SDK_INT >= 31) {
            context.getSystemService(VibratorManager::class.java)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Vibrator::class.java)
        }
        found?.takeIf { it.hasVibrator() }
    }

    /** Whether this phone can buzz softly as well as hard. One that cannot buzzes shorter instead. */
    private val graded = vibrator?.hasAmplitudeControl() == true

    /** The striker let go with [power] from nought to one. */
    fun flick(power: Float) = once(flickMillis(power), flickStrength(power))

    /** A coin of your own went down. */
    fun ownCoin() = once(10, 70)

    /** It is your turn. */
    fun turn() = once(14, 120)

    fun foul() = pattern(longArrayOf(0, 22, 90, 22), intArrayOf(0, 200, 0, 200))

    fun won() = pattern(longArrayOf(0, 14, 70, 14, 70, 28), intArrayOf(0, 110, 0, 170, 0, 255))

    private fun once(millis: Int, strength: Int) {
        if (vibrator == null) return
        play(VibrationEffect.createOneShot(millis.toLong(), if (graded) strength.coerceIn(1, 255) else VibrationEffect.DEFAULT_AMPLITUDE))
    }

    private fun pattern(times: LongArray, strengths: IntArray) {
        if (vibrator == null) return
        play(if (graded) VibrationEffect.createWaveform(times, strengths, -1) else VibrationEffect.createWaveform(times, -1))
    }

    private fun play(effect: VibrationEffect) {
        if (!wanted()) return
        try {
            if (Build.VERSION.SDK_INT >= 33) {
                vibrator?.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_TOUCH))
            } else {
                @Suppress("DEPRECATION")
                vibrator?.vibrate(effect, AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION).build())
            }
        } catch (_: RuntimeException) {
            // A phone that will not buzz is still a phone that can play.
        }
    }

    companion object {
        /** A soft shot is a short light tick and a hard one a longer firm one. */
        fun flickMillis(power: Float): Int = 8 + (12 * power.coerceIn(0f, 1f)).toInt()

        fun flickStrength(power: Float): Int = 45 + (210 * power.coerceIn(0f, 1f)).toInt()
    }
}
