package carrom.core.match

import carrom.core.net.Caps
import carrom.core.net.Chat
import carrom.core.net.Emoji
import carrom.core.net.Msg
import carrom.core.net.Pace
import carrom.core.net.Piece
import carrom.core.net.Pieces
import carrom.core.net.VoiceNote
import kotlin.random.Random

/**
 * Something one of the two players said. [ref] is a number the sender made
 * up, so that a line sent again after a dropped connection can be told from
 * the same words said twice. [note] is the length in milliseconds of a voice
 * note, whose sound is had from [Talk.soundOf], or 0 for words.
 */
data class ChatLine(val mine: Boolean, val ref: Int, val text: String, val note: Int = 0)

/**
 * What the two players say to each other during a match: words, faces and
 * voice notes. It has nothing to do with the board and never holds it up.
 *
 * Both phones do the same. Each keeps what was said in memory only, in the
 * order it was said or heard there. A line is sent at once and stays marked
 * as on its way until the other phone answers that it has it; whatever was
 * still on its way when a connection dropped is sent again on the next one,
 * and a phone that gets a line twice shows it once. A face is of the moment:
 * it is sent once and not missed.
 *
 * Lines go out in the order they were said. A voice note goes a piece at a
 * time, so that a shot made meanwhile has at most [AHEAD] of them in front
 * of it, and what is said after a note waits for it.
 *
 * Everything that arrives was made on somebody else's phone, so it is
 * measured before it is shown: words must be as [Chat.clean] leaves them, a
 * note must be what [VoiceNote] describes, and there may not be too much of
 * either in a short time.
 */
class Talk internal constructor(
    /** What this build can do, as the bits in [Caps]. */
    private val caps: Int,
    private val clock: () -> Long,
    private val send: (Msg) -> Unit,
) {
    interface Listener {
        /** A new line, from either player. The sound of a note is there already. */
        fun onSaid(line: ChatLine) {}
        fun onReacted(mine: Boolean, emoji: String) {}

        /** Whether talking is possible, or whether a line has arrived, may have changed. */
        fun onTalkChanged() {}
    }

    var listener: Listener? = null

    /** What was said, oldest first. */
    val chat: List<ChatLine> get() = said

    /** Lines, notes and faces from the other phone that made no sense or were too many. */
    var refused = 0
        private set

    private val said = ArrayList<ChatLine>()

    /** This player's lines that the other phone has not answered for, in the order they were said. */
    private val unheard = ArrayList<ChatLine>()

    // How far this connection has come: so many of [unheard] sent, and so
    // many pieces of the note after those, of which so many have arrived.
    private var out = 0
    private var sent = 0
    private var got = 0
    private var cut: List<Piece>? = null

    /** Numbers of the lines heard from the other player, for longer than the lines themselves are kept. */
    private val known = ArrayDeque<Int>()
    private val sounds = HashMap<ChatLine, ByteArray>()

    private var open = false
    private var theirCaps = Caps.NONE

    private val myPace = Pace(Chat.MOST, Chat.WINDOW_NANOS, clock)
    private val myNotePace = Pace(VoiceNote.MOST, VoiceNote.WINDOW_NANOS, clock)

    // Twice what a player may send, because a slow line delivers in bunches.
    private var theirPace = Pace(Chat.MOST * 2, Chat.WINDOW_NANOS, clock)
    private var theirNotePace = Pace(VoiceNote.MOST * 2, VoiceNote.WINDOW_NANOS, clock)

    private val pieces = Pieces()
    private var piecesOf = 0

    /** The other phone is there and has something to show a line on. */
    val canTalk: Boolean get() = open && both(Caps.TALK)

    /** And something to play a note with. */
    val canSpeak: Boolean get() = canTalk && both(Caps.VOICE)

    /** The other phone is there, but its build is from before there was any talking, or any voice notes. */
    val theyAreOlder: Boolean get() = open && !(both(Caps.TALK) && both(Caps.VOICE))

    private fun both(cap: Int): Boolean = caps and cap != 0 && theirCaps and cap != 0

    fun isSending(line: ChatLine): Boolean = line in unheard

    fun soundOf(line: ChatLine): ByteArray? = sounds[line]

    /** Send some words. False if nothing was sent: nobody to hear them, nothing in them, or too much at once. */
    fun say(text: String): Boolean {
        val clean = Chat.clean(text)
        if (clean == null || !canTalk || unheard.size >= Chat.MOST || !myPace.take()) return false
        return utter(ChatLine(mine = true, Random.nextInt(), clean), null)
    }

    /** Send a voice note, as [VoiceNote] describes it. False if it was not sent. */
    fun speak(sound: ByteArray): Boolean {
        val ms = VoiceNote.lengthMs(sound)
        if (ms == null || !canSpeak || unheard.size >= Chat.MOST || !myNotePace.take()) return false
        return utter(ChatLine(mine = true, Random.nextInt(), VoiceNote.label(ms), ms), sound)
    }

    /** React with one emoji. To a build that would show nothing for it, it goes as something said. */
    fun react(emoji: String): Boolean {
        if (!Emoji.isOne(emoji)) return false
        val old = Emoji.OLD.indexOf(emoji)
        if (old < 0 && !both(Caps.EMOJI)) return say(emoji)
        if (!canTalk || !myPace.take()) return false
        send(Msg.React(old, emoji))
        listener?.onReacted(true, emoji)
        return true
    }

    private fun utter(line: ChatLine, sound: ByteArray?): Boolean {
        if (sound != null) sounds[line] = sound
        unheard += line
        push()
        keep(line)
        return true
    }

    /** Send as much of what is waiting as may go now. */
    private fun push() {
        while (canTalk && out < unheard.size) {
            val line = unheard[out]
            val sound = sounds[line]
            if (sound == null) {
                send(Msg.Say(line.ref, line.text))
            } else if (canSpeak) {
                val all = cut ?: Pieces.of(sound).also { cut = it }
                while (sent < all.size && sent - got < AHEAD) send(Msg.Note(line.ref, all[sent++]))
                if (sent < all.size) return
            }
            onward(out + 1)
        }
    }

    private fun onward(to: Int) {
        out = to
        sent = 0
        got = 0
        cut = null
    }

    /** The other phone has this player's line numbered [ref]. */
    private fun answered(ref: Int) {
        val at = unheard.indexOfFirst { it.ref == ref }
        if (at < 0) return
        unheard.removeAt(at)
        // It may have had the note since before the last cut, and say so at its first piece.
        if (at < out) out-- else if (at == out) onward(out)
        push()
        listener?.onTalkChanged()
    }

    private fun keep(line: ChatLine) {
        said += line
        while (said.size > Chat.KEEP) said.removeAt(0)
        sounds.keys.retainAll { it in said || it in unheard }
        listener?.onSaid(line)
    }

    // ------------------------------------------------------ the connection

    /** The two sides have agreed on the match, and the other one's build can do [theirs]. */
    internal fun opened(theirs: Int) {
        open = true
        theirCaps = theirs
        onward(0)
        push()
        listener?.onTalkChanged()
    }

    internal fun closed() {
        if (!open) return
        open = false
        listener?.onTalkChanged()
    }

    /** Somebody else may take the other seat. What was said was not said to them. */
    internal fun forget() {
        closed()
        said.clear()
        unheard.clear()
        onward(0)
        known.clear()
        sounds.clear()
        theirCaps = Caps.NONE
        theirPace = Pace(Chat.MOST * 2, Chat.WINDOW_NANOS, clock)
        theirNotePace = Pace(VoiceNote.MOST * 2, VoiceNote.WINDOW_NANOS, clock)
        listener?.onTalkChanged()
    }

    // ------------------------------------------------- from the other phone

    internal fun hear(msg: Msg) {
        // Not answered, so it is sent again once the two sides agree.
        if (!open || caps and Caps.TALK == 0) return
        when (msg) {
            is Msg.Say -> if (Chat.clean(msg.text) == msg.text) take(ChatLine(mine = false, msg.ref, msg.text), null, theirPace) else refused++
            is Msg.Heard -> answered(msg.ref)
            is Msg.Got -> if (msg.ref == unheard.getOrNull(out)?.ref && msg.n in got until sent) {
                got = msg.n + 1
                push()
            }
            is Msg.React -> {
                val emoji = Emoji.read(msg.face, if (caps and Caps.EMOJI != 0) msg.emoji else "")
                if (emoji != null && theirPace.take()) listener?.onReacted(false, emoji) else refused++
            }
            is Msg.Note -> onNote(msg)
            else -> Unit
        }
    }

    private fun onNote(msg: Msg.Note) {
        if (msg.ref in known) {
            send(Msg.Heard(msg.ref))
            return
        }
        // Whatever becomes of it here, the line is free for the next.
        send(Msg.Got(msg.ref, msg.piece.n))
        if (msg.piece.n == 0) piecesOf = msg.ref
        if (caps and Caps.VOICE == 0 || msg.ref != piecesOf || !pieces.take(msg.piece)) {
            refused++
            return
        }
        val sound = pieces.whole ?: return
        val ms = VoiceNote.lengthMs(sound)
        if (ms == null || ms == 0) {
            refused++
            return
        }
        take(ChatLine(mine = false, msg.ref, VoiceNote.label(ms), ms), sound, theirNotePace)
    }

    private fun take(line: ChatLine, sound: ByteArray?, pace: Pace) {
        // Here already: only the answer was lost.
        if (line.ref !in known) {
            if (!pace.take()) {
                refused++
                return
            }
            known.addLast(line.ref)
            if (known.size > KNOWN) known.removeFirst()
            if (sound != null) sounds[line] = sound
            send(Msg.Heard(line.ref))
            keep(line)
        } else {
            send(Msg.Heard(line.ref))
        }
    }

    private companion object {
        /** Many more than can be on their way at once. */
        const val KNOWN = 4 * Chat.KEEP

        /** How many pieces of a note may be on the line at once: enough to keep a fair one busy. */
        const val AHEAD = 2
    }
}
