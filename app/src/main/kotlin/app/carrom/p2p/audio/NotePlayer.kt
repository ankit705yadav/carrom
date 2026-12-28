package app.carrom.p2p.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaDataSource
import android.media.MediaPlayer
import carrom.core.match.ChatLine

/**
 * Plays voice notes from memory, one after another, and has other apps turn
 * their music down meanwhile. Main thread only; [changed] is called whenever a
 * note begins or ends.
 */
class NotePlayer(context: Context, private val changed: () -> Unit) {
    private class Note(val line: ChatLine, val sound: ByteArray)

    private val audio = context.getSystemService(AudioManager::class.java)
    private val voice = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
        .setAudioAttributes(voice)
        .setOnAudioFocusChangeListener { if (it == AudioManager.AUDIOFOCUS_LOSS || it == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) stop() }
        .build()
    private val waiting = ArrayDeque<Note>()
    private var player: MediaPlayer? = null
    private var ready = false

    /** The note being played. */
    var line: ChatLine? = null
        private set

    /** Nothing is played while this phone is recording: it would only record itself. */
    var held = false
        set(value) {
            field = value
            if (value) end() else next()
        }

    /** How much of [line] has been heard, 0 to 1. */
    val progress: Float
        get() {
            val note = line?.note ?: return 0f
            return if (ready) ((player?.currentPosition ?: 0) / note.toFloat()).coerceIn(0f, 1f) else 0f
        }

    /** The phone is not on silent or vibrate, so sound may come out of it unasked. */
    val mayBeHeard: Boolean get() = audio.ringerMode == AudioManager.RINGER_MODE_NORMAL

    fun isDue(line: ChatLine): Boolean = line == this.line || waiting.any { it.line == line }

    /** Play it when its turn comes. */
    fun add(line: ChatLine, sound: ByteArray) {
        waiting += Note(line, sound)
        next()
    }

    /** Play it now, and nothing after it. */
    fun play(line: ChatLine, sound: ByteArray) {
        stop()
        add(line, sound)
    }

    fun stop() {
        waiting.clear()
        end()
    }

    private fun next() {
        if (held || player != null) return
        val note = waiting.removeFirstOrNull()
        if (note == null) {
            audio.abandonAudioFocusRequest(focus)
            return
        }
        line = note.line
        ready = false
        val p = MediaPlayer()
        player = p
        p.setAudioAttributes(voice)
        p.setOnPreparedListener {
            if (it !== player) return@setOnPreparedListener
            audio.requestAudioFocus(focus)
            ready = true
            it.start()
            changed()
        }
        p.setOnCompletionListener { over(it) }
        p.setOnErrorListener { it, _, _ ->
            over(it)
            true
        }
        try {
            p.setDataSource(Held(note.sound))
            p.prepareAsync()
        } catch (_: Exception) {
            over(p)
        }
        changed()
    }

    private fun over(p: MediaPlayer) {
        if (p !== player) return
        end()
        next()
    }

    /** Silence, and let go of the player. What is waiting goes on waiting. */
    private fun end() {
        val p = player ?: return
        player = null
        ready = false
        line = null
        p.release()
        if (waiting.isEmpty()) audio.abandonAudioFocusRequest(focus)
        changed()
    }

    private class Held(private val sound: ByteArray) : MediaDataSource() {
        override fun getSize(): Long = sound.size.toLong()
        override fun close() {}
        override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
            if (position >= sound.size) return -1
            val n = minOf(size, sound.size - position.toInt())
            sound.copyInto(buffer, offset, position.toInt(), position.toInt() + n)
            return n
        }
    }
}
