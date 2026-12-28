package app.carrom.p2p.audio

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/** Everything that can be heard. Where there are several of one, no two in a row are alike, as in life. */
enum class Sound(val kinds: Int = 1) {
    /** One man against another: the one sound that is a recording. See [Sfx]. */
    HIT(4),

    /** A man against the frame. */
    KNOCK(3),

    /** A man going over the lip of a pocket and down. */
    DROP(2),

    /** The striker let go. */
    FLICK,

    /** The queen is down and waits to be covered. */
    QUEEN,

    /** She is covered. */
    COVER,
    FOUL,

    /** It is your turn. */
    TURN,
    WON,
    LOST,

    /** Something said to you, and a face pulled at you. */
    TALK,
    FACE,
}

/** Repeatable noise, so that a sound is the same every time it is made. */
internal class Chance(seed: Long) {
    private var s = seed * -7046029254386353131L + 0x632BE59BD9B4E019L

    /** From -1 to 1. */
    fun either(): Float {
        s += -7046029254386353131L
        var z = s
        z = (z xor (z ushr 30)) * -4658895280553007687L
        z = (z xor (z ushr 27)) * -7723592293110705685L
        return ((z xor (z ushr 31)) ushr 40).toInt() / 8388608f - 1f
    }
}

/**
 * The game's sounds, apart from the click of two men meeting, worked out from
 * what things are made of. Something struck rings at a few pitches of its own,
 * each dying away at its own speed: that is all that tells a heavy frame from
 * a thin bar. The notes are wooden bars over tubes, and keep to one scale, so
 * whatever happens at once agrees.
 *
 * Plain Kotlin, so that a test can measure them.
 */
object Synth {
    const val RATE = 44_100

    fun make(sound: Sound, kind: Int): FloatArray {
        val c = Chance(sound.ordinal * 31L + kind + 5)
        return when (sound) {
            Sound.HIT -> error("this one is recorded")
            Sound.KNOCK -> finish(tape(0.20) { frame(0.0, 1.0, c, 1.05f - 0.05f * kind) }, 0.62f, room = 0.08f)
            Sound.DROP -> finish(
                tape(0.40) {
                    // Over the lip, down into the net, and still.
                    tick(0.0, 0.50, c, 1.20f + 0.06f * kind)
                    net(0.052 + 0.008 * kind, 0.95, c)
                    tick(0.135 + 0.012 * kind, 0.20, c, 1.42f)
                    tick(0.182 + 0.016 * kind, 0.09, c, 1.55f)
                },
                0.60f, room = 0.10f,
            )
            Sound.FLICK -> finish(
                tape(0.11) {
                    // A fingernail leaving the edge of the striker.
                    rush(0.0, 0.030, 0.85, 1900.0, 4400.0, 0.9, c) { sin(PI * it).pow(1.5) }
                    tick(0.006, 0.40, c, 0.82f)
                },
                0.36f, room = 0.06f,
            )
            Sound.QUEEN -> finish(tape(0.75) { bar(0.0, B5, 0.60, 1.0) }, 0.40f)
            Sound.COVER -> finish(
                tape(1.0) {
                    bar(0.0, B5, 0.50, 0.9)
                    bar(0.125, E6, 0.62, 1.2)
                    bar(0.125, E5, 0.30, 1.2)
                },
                0.46f,
            )
            Sound.FOUL -> finish(
                tape(0.46) {
                    frame(0.0, 0.85, c, 0.60f)
                    frame(0.145, 0.70, c, 0.48f)
                },
                0.44f,
            )
            Sound.TURN -> finish(
                tape(0.85) {
                    bar(0.0, E5, 0.50, 0.8)
                    bar(0.115, A5, 0.56, 1.0)
                },
                0.36f,
            )
            Sound.WON -> finish(
                tape(3.0) {
                    val tune = listOf(E5, FS5, A5, B5, CS6, E6)
                    tune.forEachIndexed { i, note -> bar(i * 0.105, note, 0.52 + 0.05 * i, 1.3) }
                    // The last note is rolled, as it is on wooden bars: struck again and again, softer.
                    for (k in 1..10) bar(0.525 + k * 0.068, if (k % 2 == 0) E6 else B5, 0.36 * 0.85.pow(k), 1.0)
                    for (note in listOf(E4, B4, E5)) bar(1.26, note, if (note < 400) 0.44 else 0.36, 2.4)
                },
                0.74f,
            )
            Sound.LOST -> finish(
                tape(1.35) {
                    bar(0.0, CS5, 0.50, 1.0)
                    bar(0.21, A4, 0.50, 1.1)
                    bar(0.46, E4, 0.56, 1.7)
                },
                0.40f,
            )
            // Two knuckles on the edge of the table, to be noticed and not to interrupt.
            Sound.TALK -> finish(
                tape(0.24) {
                    tick(0.0, 0.50, c, 0.62f)
                    tick(0.085, 0.62, c, 0.70f)
                },
                0.34f, room = 0.08f,
            )
            Sound.FACE -> finish(
                tape(0.45) {
                    bar(0.0, A5, 0.40, 0.45)
                    bar(0.075, CS6, 0.50, 0.55)
                },
                0.32f,
            )
        }
    }

    // E, F sharp, A, B and C sharp: five notes with no half step between any two, so none can clash.
    private const val E4 = 329.63
    private const val A4 = 440.0
    private const val B4 = 493.88
    private const val CS5 = 554.37
    private const val E5 = 659.26
    private const val FS5 = 739.99
    private const val A5 = 880.0
    private const val B5 = 987.77
    private const val CS6 = 1108.73
    private const val E6 = 1318.51

    /** The notes the tune is made of, for whoever wants to check it. */
    val SCALE = listOf(E4, A4, B4, CS5, E5, FS5, A5, B5, CS6, E6)

    private class Tape(seconds: Double) {
        val s = FloatArray((seconds * RATE).toInt())

        /**
         * Something struck at [at]: it rings at each of [pitches], dying away in
         * [times] seconds, as loud as [parts]. [soft] is how long the blow
         * lasts, in seconds; the softer it is the fewer high pitches it wakes.
         */
        fun struck(at: Double, hard: Double, pitches: DoubleArray, times: DoubleArray, parts: DoubleArray, soft: Double) {
            val from = (at * RATE).toInt()
            for (m in pitches.indices) {
                if (pitches[m] > RATE * 0.45) continue
                val w = 2 * PI * pitches[m] / RATE
                val decay = exp(-1.0 / (times[m] * RATE))
                // How much of a blow this soft reaches a pitch this high.
                val woken = exp(-(pitches[m] * soft).pow(2) * 2.2)
                val a = 2 * decay * cos(w)
                val b = decay * decay
                var y1 = 0.0
                var y2 = 0.0
                val push = hard * parts[m] * woken * sin(w)
                val rise = max(1, (soft * RATE * 0.5).toInt())
                for (i in 0 until min(s.size - from, (times[m] * 8 * RATE).toInt())) {
                    // The blow itself is a smooth push and not a click.
                    val x = if (i < rise) push / rise * 2 * sin(PI * (i + 0.5) / rise).pow(2) else 0.0
                    val y = x + a * y1 - b * y2
                    y2 = y1
                    y1 = y
                    s[from + i] += y.toFloat()
                }
            }
        }

        /** Breath moving from [f0] to [f1] hertz, shaped by [shape] over its length. */
        fun rush(at: Double, long: Double, hard: Double, f0: Double, f1: Double, narrow: Double, c: Chance, shape: (Double) -> Double) {
            val from = (at * RATE).toInt()
            val n = min(s.size - from, (long * RATE).toInt())
            var low = 0.0
            var band = 0.0
            for (i in 0 until n) {
                val t = i.toDouble() / n
                val f = 2 * sin(PI * min(0.24, f0 * (f1 / f0).pow(t) / RATE))
                low += f * band
                val high = c.either() - low - narrow * band
                band += f * high
                s[from + i] += (band * hard * shape(t)).toFloat()
            }
        }
    }

    private fun tape(seconds: Double, play: Tape.() -> Unit) = Tape(seconds).apply(play)

    /** A small disc of hard wood touching something: high, dry and over at once. */
    private fun Tape.tick(at: Double, hard: Double, c: Chance, size: Float) {
        val k = size.toDouble()
        struck(
            at, hard, doubleArrayOf(1180 * k, 2650 * k, 4300 * k),
            doubleArrayOf(0.012, 0.007, 0.004), doubleArrayOf(1.0, 0.55 + 0.10 * c.either(), 0.25), 0.00018,
        )
        rush(at, 0.010, hard * 0.05, 3000.0, 1800.0, 1.2, c) { exp(-it * 6) }
    }

    /** A man against the frame: the man clicks, and the heavy lacquered rail answers lower and rounder. */
    private fun Tape.frame(at: Double, hard: Double, c: Chance, size: Float) {
        val k = size.toDouble()
        struck(
            at, hard, doubleArrayOf(452 * k, 1040 * k, 1860 * k, 2980 * k),
            doubleArrayOf(0.030, 0.017, 0.009, 0.005), doubleArrayOf(1.0, 0.52 + 0.12 * c.either(), 0.28, 0.12), 0.00032,
        )
        // The board under it, which is what makes it a knock and not a tap.
        struck(at, hard, doubleArrayOf(148.0, 262.0), doubleArrayOf(0.046, 0.030), doubleArrayOf(0.42, 0.32), 0.0015)
        rush(at, 0.020, hard * 0.05, 1500.0, 700.0, 1.2, c) { exp(-it * 6) }
    }

    /** The net under a pocket taking a man's weight. */
    private fun Tape.net(at: Double, hard: Double, c: Chance) {
        struck(at, hard * 0.9, doubleArrayOf(118.0, 176.0, 262.0), doubleArrayOf(0.050, 0.036, 0.022), doubleArrayOf(1.0, 0.7, 0.4), 0.0028)
        rush(at, 0.09, hard * 0.30, 1100.0, 320.0, 1.3, c) { exp(-it * 5) }
    }

    /** A wooden bar struck with a soft mallet, over a tube cut to its note. */
    private fun Tape.bar(at: Double, pitch: Double, hard: Double, long: Double) {
        val time = long * 0.30 * (440 / pitch).pow(0.45)
        // A bar rings at its note, two octaves above it, and higher still; the high ones are gone almost at once.
        struck(at, hard, doubleArrayOf(pitch, pitch * 4.0, pitch * 9.6), doubleArrayOf(time, time * 0.20, time * 0.07), doubleArrayOf(1.0, 0.26, 0.08), 0.00030)
        // The air in the tube, which is what makes it sing.
        struck(at, hard * 0.34, doubleArrayOf(pitch * 1.002), doubleArrayOf(time * 1.7), doubleArrayOf(1.0), 0.0012)
        // The mallet.
        struck(at, hard * 0.10, doubleArrayOf(900.0, 2100.0), doubleArrayOf(0.006, 0.004), doubleArrayOf(1.0, 0.5), 0.0002)
    }

    /** Put it in a small room, take out what cannot be heard but wastes the speaker, and set how loud it is. */
    private fun finish(t: Tape, loud: Float, room: Float = 0.16f): FloatArray {
        val dry = t.s
        val tail = (0.12 * RATE).toInt()
        val wet = FloatArray(dry.size + tail)
        // Four echoes of slightly different lengths, blurred together.
        for (length in intArrayOf(1019, 1361, 1597, 1951)) {
            val line = FloatArray(length)
            var p = 0
            var dull = 0f
            for (i in wet.indices) {
                val back = line[p]
                dull += 0.42f * (back - dull)
                line[p] = (if (i < dry.size) dry[i] else 0f) + dull * 0.62f
                p = (p + 1) % length
                wet[i] += back * 0.25f
            }
        }
        for (length in intArrayOf(241, 83)) {
            val line = FloatArray(length)
            var p = 0
            for (i in wet.indices) {
                val back = line[p]
                val x = wet[i]
                wet[i] = back - 0.6f * x
                line[p] = x + 0.6f * wet[i]
                p = (p + 1) % length
            }
        }
        val out = FloatArray(wet.size) { (if (it < dry.size) dry[it] else 0f) + room * wet[it] }
        // Phone speakers give up below about 110 hertz.
        val k = exp(-2 * PI * 95 / RATE).toFloat()
        var x1 = 0f
        var y1 = 0f
        for (i in out.indices) {
            val y = k * (y1 + out[i] - x1)
            x1 = out[i]
            y1 = y
            out[i] = y
        }
        var peak = 1e-6f
        for (v in out) peak = max(peak, abs(v))
        val fade = (0.05 * RATE).toInt()
        for (i in out.indices) {
            val v = out[i] / peak * loud
            // Round off the very tops instead of letting them stand alone.
            out[i] = (v * (1 - 0.12f * v * v)) * min(1f, (out.size - 1 - i) / fade.toFloat()) * min(1f, i / 10f)
        }
        return out
    }
}
