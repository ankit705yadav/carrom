package app.carrom.p2p.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Random
import kotlin.concurrent.thread
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/**
 * The game's four sounds, synthesized at startup instead of shipped as files:
 * coin on coin, striker on coin, a knock on the cushion, and a drop into a
 * pocket. Each is written once to the cache as a short WAV so [SoundPool] can
 * play many at once with low latency.
 */
class Sfx(context: Context) {
    private val pool: SoundPool = SoundPool.Builder()
        .setMaxStreams(8)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build(),
        )
        .build()

    @Volatile private var click = 0
    @Volatile private var strike = 0
    @Volatile private var knock = 0
    @Volatile private var drop = 0
    private val loaded = HashSet<Int>()

    // A break makes dozens of contacts in a few frames. Playing them all turns
    // to noise, so each kind is held to a few per frame.
    private var budget = PER_FRAME

    init {
        pool.setOnLoadCompleteListener { _, id, status ->
            if (status == 0) synchronized(loaded) { loaded.add(id) }
        }
        val dir = File(context.cacheDir, "sfx").apply { mkdirs() }
        thread(name = "sfx-synth", isDaemon = true) {
            try {
                click = load(dir, "click", coinClick())
                strike = load(dir, "strike", strikerHit())
                knock = load(dir, "knock", cushionKnock())
                drop = load(dir, "drop", pocketDrop())
            } catch (_: Throwable) {
                // No sound is better than no game.
            }
        }
    }

    /** Call once per drawn frame. */
    fun newFrame() {
        budget = PER_FRAME
    }

    fun bodiesHit(speed: Double, strikerInvolved: Boolean) {
        val loudness = (speed / 320.0).toFloat().coerceIn(0f, 1f)
        if (loudness < 0.04f) return
        play(if (strikerInvolved) strike else click, loudness, 0.94f + 0.16f * loudness)
    }

    fun cushionHit(speed: Double) {
        val loudness = (speed / 300.0).toFloat().coerceIn(0f, 1f)
        if (loudness < 0.05f) return
        play(knock, loudness * 0.9f, 0.92f + 0.14f * loudness)
    }

    fun pocketed() {
        budget = maxOf(budget, 1)
        play(drop, 0.9f, 1f)
    }

    /** The striker leaving the finger. */
    fun flick(power: Float) {
        budget = maxOf(budget, 1)
        play(strike, 0.25f + 0.35f * power, 0.8f)
    }

    fun release() {
        pool.release()
    }

    private fun play(id: Int, volume: Float, rate: Float) {
        if (id == 0 || budget <= 0) return
        if (!synchronized(loaded) { loaded.contains(id) }) return
        budget--
        pool.play(id, volume, volume, 1, 0, rate)
    }

    private fun load(dir: File, name: String, samples: ShortArray): Int {
        val file = File(dir, "$name-v$VERSION.wav")
        if (!file.exists()) file.writeBytes(wav(samples))
        return pool.load(file.path, 1)
    }

    private companion object {
        const val RATE = 44_100
        const val PER_FRAME = 3

        /** Bump when a sound changes so the cached file is rewritten. */
        const val VERSION = 1

        fun render(millis: Int, wave: (t: Double, noise: Double) -> Double): ShortArray {
            val n = RATE * millis / 1000
            val random = Random(7)
            var smooth = 0.0
            return ShortArray(n) { i ->
                val t = i.toDouble() / RATE
                // Low-passed noise sounds like wood; white noise sounds like hiss.
                smooth += 0.35 * (random.nextDouble() * 2.0 - 1.0 - smooth)
                // A few samples of fade-in avoids a click at the start.
                val attack = if (i < 40) i / 40.0 else 1.0
                (wave(t, smooth) * attack).coerceIn(-1.0, 1.0).times(Short.MAX_VALUE * 0.9).toInt().toShort()
            }
        }

        fun tone(hz: Double, t: Double): Double = sin(2.0 * PI * hz * t)

        fun coinClick() = render(45) { t, noise ->
            exp(-t * 210.0) * (0.55 * tone(2650.0, t) + 0.30 * tone(4300.0, t) + 0.55 * noise)
        }

        fun strikerHit() = render(60) { t, noise ->
            exp(-t * 150.0) * (0.60 * tone(1480.0, t) + 0.28 * tone(3050.0, t) + 0.50 * noise)
        }

        fun cushionKnock() = render(80) { t, noise ->
            exp(-t * 85.0) * (0.70 * tone(410.0, t) + 0.25 * tone(880.0, t) + 0.45 * noise)
        }

        fun pocketDrop() = render(220) { t, noise ->
            // A falling thump, then the coin rattling to a stop in the net.
            val thump = exp(-t * 26.0) * tone(170.0 - 260.0 * t, t)
            val rattle = if (t > 0.05) exp(-(t - 0.05) * 30.0) * noise * 0.7 else 0.0
            0.75 * thump + rattle
        }

        /** 16-bit mono PCM in a minimal WAV container. */
        fun wav(samples: ShortArray): ByteArray {
            val dataBytes = samples.size * 2
            val b = ByteBuffer.allocate(44 + dataBytes).order(ByteOrder.LITTLE_ENDIAN)
            b.put("RIFF".toByteArray()).putInt(36 + dataBytes).put("WAVE".toByteArray())
            b.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1)
            b.putInt(RATE).putInt(RATE * 2).putShort(2).putShort(16)
            b.put("data".toByteArray()).putInt(dataBytes)
            for (s in samples) b.putShort(s)
            return b.array()
        }
    }
}
