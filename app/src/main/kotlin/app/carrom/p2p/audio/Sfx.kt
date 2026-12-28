package app.carrom.p2p.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import app.carrom.p2p.R
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.concurrent.thread
import kotlin.math.pow

/**
 * Plays the click of two men meeting, which is a recording, and what [Synth]
 * makes. Each made sound is written once to the cache as a short WAV, so
 * [SoundPool] can play several at once with low latency.
 */
class Sfx(context: Context, private val wanted: () -> Boolean = { true }) {
    private val pool: SoundPool = SoundPool.Builder()
        .setMaxStreams(10)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build(),
        )
        .build()

    /** How loud all of it is, from nought to one. Turned down while somebody is speaking. */
    var level = 1f

    private val ids = Sound.entries.map { IntArray(it.kinds) }
    private val turn = IntArray(Sound.entries.size)
    private val loaded = HashSet<Int>()

    // A break makes dozens of contacts in a few frames. Playing them all turns
    // to noise, so only the first few of a frame are heard. They are the
    // hardest ones: everything after them is what they set moving.
    private var budget = PER_FRAME

    init {
        pool.setOnLoadCompleteListener { _, id, status ->
            if (status == 0) synchronized(loaded) { loaded.add(id) }
        }
        val app = context.applicationContext
        val dir = File(app.cacheDir, "sfx").apply { mkdirs() }
        thread(name = "sfx-synth", isDaemon = true) {
            try {
                val now = HashSet<String>()
                RECORDED.forEachIndexed { kind, id -> pool.load(app, id, 1).let { synchronized(loaded) { ids[Sound.HIT.ordinal][kind] = it } } }
                for (s in Sound.entries - Sound.HIT) for (kind in 0 until s.kinds) {
                    val file = File(dir, "${s.name.lowercase()}-$kind-v$VERSION.wav")
                    now += file.name
                    if (!file.exists()) {
                        // Whole or not at all, in case the app is closed halfway.
                        val part = File(dir, "${file.name}.part")
                        part.writeBytes(wav(Synth.make(s, kind)))
                        part.renameTo(file)
                    }
                    val id = pool.load(file.path, 1)
                    synchronized(loaded) { ids[s.ordinal][kind] = id }
                }
                dir.listFiles()?.filter { it.name !in now }?.forEach { it.delete() }
            } catch (_: Throwable) {
                // No sound is better than no game.
            }
        }
    }

    /** Call once per drawn frame. */
    fun newFrame() {
        budget = PER_FRAME
    }

    /** Two men met, closing at [speed] centimetres a second. */
    fun bodiesHit(speed: Double, strikerInvolved: Boolean) {
        val loud = loudness(speed)
        if (loud == 0f || budget <= 0) return
        budget--
        // The striker is three times the weight of a coin, and sounds it.
        if (strikerInvolved) play(Sound.HIT, loud, 0.74f + 0.12f * loud) else play(Sound.HIT, loud * 0.85f, 0.96f + 0.18f * loud)
    }

    fun cushionHit(speed: Double) {
        val loud = loudness(speed)
        if (loud == 0f || budget <= 0) return
        budget--
        play(Sound.KNOCK, loud * 0.9f, 0.93f + 0.14f * loud)
    }

    fun pocketed() = play(Sound.DROP, 0.9f)

    /** The striker leaving the finger, with [power] from nought to one. */
    fun flick(power: Float) = play(Sound.FLICK, 0.45f + 0.55f * power, 0.92f + 0.16f * power)

    fun play(sound: Sound, volume: Float = 1f, rate: Float = 1f) {
        if (!wanted()) return
        val kind = turn[sound.ordinal]
        turn[sound.ordinal] = (kind + 1) % sound.kinds
        val id = synchronized(loaded) { ids[sound.ordinal][kind].takeIf { it in loaded } } ?: return
        val v = volume.coerceIn(0f, 1f) * level
        if (v == 0f) return
        pool.play(id, v, v, 1, 0, rate.coerceIn(0.5f, 2f))
    }

    fun release() = pool.release()

    companion object {
        private const val PER_FRAME = 3

        /** Bump when a made sound changes so the cached files are made again. */
        private const val VERSION = 2

        /** Chips struck together, from Casino Audio by Kenney (kenney.nl), CC0, cut to begin at the click. */
        private val RECORDED = intArrayOf(R.raw.hit_1, R.raw.hit_2, R.raw.hit_3, R.raw.hit_4)

        /** A meeting slower than this, in centimetres a second, is two men coming to rest against each other, and silent. */
        const val SILENT_BELOW = 3.0

        /** A meeting as fast as this is as loud as it gets. */
        const val LOUDEST_AT = 150.0

        /**
         * How loud a meeting at [speed] is, from nought to one. The ear hears
         * ratios, so a touch a tenth as hard is still a quarter as loud.
         */
        fun loudness(speed: Double): Float =
            if (speed < SILENT_BELOW) 0f else (speed / LOUDEST_AT).coerceAtMost(1.0).pow(0.6).toFloat()
    }
}

/** 16-bit mono PCM in a minimal WAV container. */
internal fun wav(samples: FloatArray): ByteArray {
    val dataBytes = samples.size * 2
    val b = ByteBuffer.allocate(44 + dataBytes).order(ByteOrder.LITTLE_ENDIAN)
    b.put("RIFF".toByteArray()).putInt(36 + dataBytes).put("WAVE".toByteArray())
    b.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1)
    b.putInt(Synth.RATE).putInt(Synth.RATE * 2).putShort(2).putShort(16)
    b.put("data".toByteArray()).putInt(dataBytes)
    for (s in samples) b.putShort((s.coerceIn(-1f, 1f) * Short.MAX_VALUE).toInt().toShort())
    return b.array()
}
