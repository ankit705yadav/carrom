package app.carrom.p2p.game

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.structuralEqualityPolicy
import app.carrom.p2p.audio.NotePlayer
import app.carrom.p2p.audio.Recorder
import app.carrom.p2p.audio.Sfx
import app.carrom.p2p.audio.Sound
import app.carrom.p2p.data.Lines
import app.carrom.p2p.data.Reactions
import app.carrom.p2p.data.Sayings
import app.carrom.p2p.data.Senses
import carrom.core.match.ChatLine
import carrom.core.match.MatchSession
import carrom.core.match.Talk
import carrom.core.net.VoiceNote
import carrom.core.rules.SEAT_GUEST
import carrom.core.rules.SEAT_HOST
import java.util.zip.CRC32

/** Something a player said, or an [emoji] they reacted with, shown over their tray for [left] more nanoseconds. A [note] stays until it has been heard. */
class Bubble(val text: String, val emoji: String?, internal var left: Long, val note: ChatLine? = null)

/** A word of help over the buttons, for [left] more nanoseconds. With [settings], tapping it opens the phone's settings for this app. */
class Hint(val text: String, val settings: Boolean, internal var left: Long)

/**
 * What this phone does with the talk of a match: shows it over the trays for
 * a moment, keeps count of what has not been read, records and plays voice
 * notes, and keeps the game's own sounds down meanwhile. The screen reads
 * from here and calls back into it.
 *
 * Main thread only.
 */
class Talking(
    context: Context,
    private val session: MatchSession,
    /** What the player wants to hear and feel. Without it nothing makes a sound. */
    private val senses: Senses?,
    /** What the player keeps ready to say. Without it, what everyone starts with. */
    private val sayings: Sayings?,
    private val sfx: Sfx?,
    /** Write what is said to the log, for the automatic checks. */
    private val report: Boolean,
) : Talk.Listener {

    val talk: Talk = session.talk

    /** Changes whenever something shown here may have. */
    var revision by mutableIntStateOf(0)
        private set

    /** Lines from the friend that came while the chat was closed. */
    var unread = 0
        private set

    /** The chat is drawn up over the table. */
    var chatIsOpen by mutableStateOf(false)
        private set

    // This player's and the friend's.
    private val bubbles = arrayOfNulls<Bubble>(2)
    private var poppedAt = 0L
    private var visible = false
    private var closed = false
    private val handler = Handler(Looper.getMainLooper())

    init {
        talk.listener = this
    }

    fun shown() {
        visible = true
    }

    /** The app left the screen: nobody goes on being recorded, and nothing goes on being played. */
    fun hidden() {
        visible = false
        cancelRecording()
        player.stop()
    }

    fun close() {
        if (closed) return
        hidden()
        closed = true
        talk.listener = null
        handler.removeCallbacksAndMessages(null)
        recorder.release()
    }

    /** Whether holding a button may be answered with a tick in the hand. */
    val felt: Boolean get() = senses?.touch == true

    val reactions: List<String> get() = sayings?.reactions ?: Reactions.FIRST
    val lines: List<String> get() = sayings?.lines ?: Lines.FIRST

    /** What to show next of holding and sliding, or 2 when there is nothing left to show. */
    val taught: Int get() = sayings?.taught ?: 2

    fun learned(step: Int) {
        sayings?.learned(step)
    }

    fun bubble(mine: Boolean): Bubble? = bubbles[if (mine) 0 else 1]

    fun openChat(open: Boolean) {
        chatIsOpen = open
        unread = 0
        // What is about to be read in the chat need not stand over a tray as well.
        if (open) for (i in bubbles.indices) if (bubbles[i]?.emoji == null) bubbles[i] = null
        revision++
    }

    /** Say it, or say why not. True if it went. */
    fun say(text: String): Boolean {
        val said = talk.say(text)
        if (!said) tell(if (talk.canTalk) TOO_MUCH else silence())
        return said
    }

    fun react(emoji: String) {
        if (!talk.react(emoji)) tell(if (talk.canTalk) TOO_MUCH else silence())
    }

    /** Why nobody can be talked to right now. */
    fun silence(): String {
        val friend = session.peerName.ifEmpty { "Your opponent" }
        return when {
            session.peerLeft -> "$friend has left the game."
            talk.theyAreOlder -> "$friend has an older Carrom, from before there was a chat. It works once they update."
            else -> "Not connected. You can talk again when the connection is back."
        }
    }

    override fun onSaid(line: ChatLine) {
        // What is read in the chat need not be said again over the table.
        if (!chatIsOpen) bubbles[if (line.mine) 0 else 1] = Bubble(line.text, null, WORDS_NANOS, line.takeIf { it.note > 0 })
        if (!line.mine) {
            if (!chatIsOpen) unread++
            val sound = talk.soundOf(line)
            if (sound != null && visible && senses?.aloud == true && player.mayBeHeard) player.add(line, sound) else pop(Sound.TALK)
        }
        if (report) {
            Log.i(GameController.TEST_TAG, "said seat=${seatOf(line.mine)} ref=${line.ref} text=${line.text}")
            talk.soundOf(line)?.let {
                Log.i(GameController.TEST_TAG, "noted seat=${seatOf(line.mine)} ref=${line.ref} ms=${line.note} sum=${CRC32().apply { update(it) }.value}")
            }
        }
        revision++
    }

    /** It was all read before this app was closed, so nothing pops up and nothing counts as new. */
    override fun onRecalled() {
        if (report) Log.i(GameController.TEST_TAG, "recalled refs=${talk.chat.joinToString(",") { it.ref.toString() }}")
        revision++
    }

    override fun onFetched(line: ChatLine, sound: ByteArray?) {
        if (line != fetching) return
        fetching = null
        // Whoever has gone to another app has not asked to hear it there.
        if (sound == null) tell(if (talk.canSpeak) GONE else silence()) else if (visible) player.play(line, sound)
        revision++
    }

    override fun onReacted(mine: Boolean, emoji: String) {
        bubbles[if (mine) 0 else 1] = Bubble("", emoji, FACE_NANOS)
        if (!mine) pop(Sound.FACE)
        if (report) Log.i(GameController.TEST_TAG, "reacted seat=${seatOf(mine)} emoji=$emoji")
        revision++
    }

    override fun onTalkChanged() {
        // Whoever took the other seat has not said any of this.
        if (talk.chat.isEmpty()) {
            unread = 0
            fetching = null
            bubbles.fill(null)
            player.stop()
        }
        revision++
    }

    private fun seatOf(mine: Boolean): Int = if (mine == (session.localSeat == SEAT_HOST)) SEAT_HOST else SEAT_GUEST

    /** Once, however many lines arrive together after being away. */
    private fun pop(sound: Sound) {
        val now = SystemClock.elapsedRealtime()
        if (visible && now - poppedAt > 200) sfx?.play(sound)
        poppedAt = now
    }

    // --------------------------------------------------------- voice notes

    private val recorder = Recorder(context.applicationContext)
    private val player = NotePlayer(context.applicationContext) {
        balance()
        revision++
    }

    /** When the recording under way began, on the clock that counts since the phone was started, or 0. */
    var recordingSince by mutableLongStateOf(0L)
        private set

    /** How loud whoever is recording is, 0 to 1. */
    val recordingLevel: Float get() = recorder.level

    var hint by mutableStateOf<Hint?>(null)
        private set

    /** The note being played, and how much of it has been heard. */
    val playing: ChatLine? get() = player.line
    var heard by mutableFloatStateOf(0f)
        private set

    /** The old note that was tapped, while its sound is on the way from the other phone. */
    var fetching: ChatLine? = null
        private set

    fun tell(text: String, settings: Boolean = false) {
        hint = Hint(text, settings, HINT_NANOS)
    }

    fun hintTaken() {
        hint = null
    }

    /** Voices first: the game is silent while one is recorded and keeps low while one is played. */
    private fun balance() {
        sfx?.level = if (recordingSince != 0L) 0f else if (player.line != null) 0.3f else 1f
    }

    /** False, with a [hint] saying why, if there is no use in recording now. */
    fun startRecording(): Boolean {
        if (closed || !visible || recordingSince != 0L) return false
        if (!talk.canSpeak) {
            tell(silence())
            return false
        }
        hint = null
        recordingSince = SystemClock.elapsedRealtime()
        player.held = true
        balance()
        recorder.start {
            if (recordingSince == 0L) return@start
            endRecording()
            tell("The microphone cannot be used right now. Another app may have it.")
        }
        return true
    }

    /** Send what was recorded. */
    fun finishRecording() {
        if (recordingSince == 0L) return
        val ms = SystemClock.elapsedRealtime() - recordingSince
        if (ms < VoiceNote.MIN_MS) {
            cancelRecording()
            tell("Hold to record, and let go to send.")
            return
        }
        endRecording()
        recorder.finish { sound ->
            when {
                closed -> {}
                sound == null -> tell("Nothing was recorded. Try again.")
                !talk.speak(sound) -> tell(if (talk.canSpeak) TOO_MUCH else silence())
            }
        }
    }

    fun cancelRecording() {
        if (recordingSince == 0L) return
        endRecording()
        recorder.cancel()
    }

    private fun endRecording() {
        recordingSince = 0L
        player.held = false
        balance()
    }

    /** Hold the microphone for [ms], as a finger would. */
    fun recordForTest(ms: Long) {
        if (startRecording()) handler.postDelayed(::finishRecording, ms)
    }

    /** Play a note from the chat, or stop it if it is the one being played. */
    fun play(line: ChatLine) {
        if (player.line == line) return player.stop()
        val sound = talk.soundOf(line)
        fetching = null
        when {
            sound != null -> player.play(line, sound)
            talk.fetch(line) -> fetching = line
            else -> tell(if (talk.canSpeak) GONE else silence())
        }
        revision++
    }

    // --------------------------------------------------------------- time

    /** Called once per drawn frame with the time since the last one. */
    fun onFrame(elapsed: Long) {
        for (i in bubbles.indices) {
            val b = bubbles[i] ?: continue
            if (b.note != null && player.isDue(b.note)) continue
            b.left -= elapsed
            if (b.left > 0) continue
            bubbles[i] = null
            revision++
        }
        if (recordingSince != 0L && SystemClock.elapsedRealtime() - recordingSince >= VoiceNote.MAX_MS) finishRecording()
        val now = if (player.line == null) 0f else player.progress
        if (now != heard) heard = now
        hint?.let { h ->
            h.left -= elapsed
            if (h.left <= 0) hint = null
        }
    }

    private companion object {
        const val WORDS_NANOS = 4_500_000_000L
        const val FACE_NANOS = 2_600_000_000L
        const val HINT_NANOS = 4_000_000_000L
        const val GONE = "Neither phone has the sound of that one any more."
        const val TOO_MUCH = "That was a lot at once. Wait a few seconds and try again."
    }
}

/**
 * Something that is read off [talking] after every event, and passed on to
 * the screen only when it has really changed.
 */
@Composable
internal fun <T> watch(talking: Talking, what: (Talking) -> T): T {
    val value = remember(talking) {
        derivedStateOf(structuralEqualityPolicy()) {
            talking.revision
            what(talking)
        }
    }
    return value.value
}
