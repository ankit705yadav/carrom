package app.carrom.p2p.audio

import android.annotation.SuppressLint
import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import carrom.core.net.VoiceNote
import java.io.File
import java.io.RandomAccessFile

/**
 * Records one voice note at a time, as [VoiceNote] describes it. The file it
 * goes into has no name: it is taken out of its folder as soon as it is open,
 * so what was said is gone from the phone when the note has been read back.
 *
 * Call from the main thread, which hears back too. The recorder itself can take
 * a tenth of a second over each step and has a thread of its own.
 */
class Recorder(private val context: Context) {
    private val main = Handler(Looper.getMainLooper())
    private val thread = HandlerThread("recorder").apply { start() }
    private val work = Handler(thread.looper)

    // Touched only on that thread.
    private var recorder: MediaRecorder? = null
    private var file: RandomAccessFile? = null

    /** How loud it is right now, 0 to 1, so that the speaker can see they are being heard. */
    @Volatile
    var level = 0f
        private set

    private val listen = object : Runnable {
        override fun run() {
            val r = recorder ?: return
            val peak = try {
                r.maxAmplitude
            } catch (_: RuntimeException) {
                0
            }
            // Speech is quiet by the numbers, so the low end is spread out.
            level = kotlin.math.sqrt((peak / 14_000f).coerceIn(0f, 1f))
            work.postDelayed(this, 70)
        }
    }

    /** The permission has to be there already. [failed] is called if the microphone cannot be had. */
    fun start(failed: () -> Unit) {
        work.post {
            letGo()
            try {
                open()
                work.post(listen)
            } catch (_: Exception) {
                letGo()
                main.post(failed)
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun open() {
        val named = File.createTempFile("note", null, context.cacheDir)
        val f = try {
            RandomAccessFile(named, "rw")
        } finally {
            named.delete()
        }
        file = f
        val r = if (Build.VERSION.SDK_INT >= 31) {
            MediaRecorder(context)
        } else {
            @Suppress("DEPRECATION")
            MediaRecorder()
        }
        recorder = r
        r.setAudioSource(MediaRecorder.AudioSource.MIC)
        r.setOutputFormat(MediaRecorder.OutputFormat.AAC_ADTS)
        r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
        r.setAudioChannels(1)
        r.setAudioSamplingRate(VoiceNote.RATE)
        r.setAudioEncodingBitRate(VoiceNote.BITS_PER_SECOND)
        r.setOutputFile(f.fd)
        r.prepare()
        r.start()
    }

    /** Forget what was being recorded. */
    fun cancel() {
        work.post(::letGo)
    }

    /** Stop, and hand over the note, or null if there is none worth sending. */
    fun finish(done: (ByteArray?) -> Unit) {
        // People let go on their last word. This is the end of it.
        work.postDelayed({
            val sound = try {
                recorder?.stop()
                file?.let { f -> ByteArray(f.length().coerceAtMost(VoiceNote.MAX_BYTES + 1L).toInt()).also { f.seek(0); f.readFully(it) } }
            } catch (_: Exception) {
                null
            }
            letGo()
            main.post { done(sound?.takeIf { VoiceNote.lengthMs(it) != null }) }
        }, TAIL_MS)
    }

    private fun letGo() {
        work.removeCallbacks(listen)
        level = 0f
        try {
            recorder?.release()
        } catch (_: RuntimeException) {
            // It never got going.
        }
        recorder = null
        file?.close()
        file = null
    }

    fun release() {
        work.post(::letGo)
        thread.quitSafely()
    }

    private companion object {
        const val TAIL_MS = 140L
    }
}
