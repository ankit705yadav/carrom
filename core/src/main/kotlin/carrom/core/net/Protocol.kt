package carrom.core.net

import carrom.core.rules.GameState
import carrom.core.rules.QUEEN_COVERED
import carrom.core.rules.QUEEN_ON_BOARD
import carrom.core.sim.BLACK
import carrom.core.sim.COIN_COUNT
import carrom.core.sim.HALF_BOARD
import carrom.core.sim.NOBODY
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * A settled [GameState] on the wire or on disk. Positions travel as the raw
 * 64 bits of each double, so what arrives is exactly what was sent no matter
 * how the text encoding prints numbers.
 */
@Serializable
class StateDto(
    val matchId: Long,
    val board: Int,
    val turn: Int,
    val toMove: Int,
    val queen: Int,
    val queenOwner: Int,
    val due: List<Int>,
    val winner: Int,
    val lastPoints: Int,
    val points: List<Int>,
    /** Bit i is set when coin i is pocketed. */
    val pocketed: Int,
    val x: List<Long>,
    val y: List<Long>,
)

fun GameState.toDto(): StateDto {
    var mask = 0
    for (i in 0 until COIN_COUNT) if (pocketed[i]) mask = mask or (1 shl i)
    return StateDto(
        matchId = matchId,
        board = board,
        turn = turn,
        toMove = toMove,
        queen = queen,
        queenOwner = queenOwner,
        due = listOf(due[0], due[1]),
        winner = winner,
        lastPoints = lastPoints,
        points = listOf(points[0], points[1]),
        pocketed = mask,
        x = List(COIN_COUNT) { x[it].toRawBits() },
        y = List(COIN_COUNT) { y[it].toRawBits() },
    )
}

/** Null if the data is malformed. It came from another device, so check it. */
fun StateDto.toState(): GameState? {
    if (x.size != COIN_COUNT || y.size != COIN_COUNT || due.size != 2 || points.size != 2) return null
    if (board < 1 || turn < 0 || toMove !in 0..BLACK) return null
    if (queen !in QUEEN_ON_BOARD..QUEEN_COVERED || queenOwner !in NOBODY..BLACK || winner !in NOBODY..BLACK) return null
    if (due.any { it < 0 } || points.any { it < 0 } || lastPoints < 0) return null
    val s = GameState(matchId)
    s.board = board
    s.turn = turn
    s.toMove = toMove
    s.queen = queen
    s.queenOwner = queenOwner
    s.due[0] = due[0]
    s.due[1] = due[1]
    s.winner = winner
    s.lastPoints = lastPoints
    s.points[0] = points[0]
    s.points[1] = points[1]
    for (i in 0 until COIN_COUNT) {
        s.pocketed[i] = pocketed and (1 shl i) != 0
        val px = Double.fromBits(x[i])
        val py = Double.fromBits(y[i])
        // On the board, and a number at all: this also turns away NaN and infinities.
        if (!(px >= -HALF_BOARD && px <= HALF_BOARD && py >= -HALF_BOARD && py <= HALF_BOARD)) return null
        s.x[i] = px
        s.y[i] = py
    }
    return s
}

/** Everything two devices say to each other. Doubles are raw bits throughout. */
@Serializable
sealed class Msg {
    /** Where the opponent is lining up, sent a few times a second while aiming. */
    @Serializable
    @SerialName("aim")
    class Aim(
        val board: Int,
        val turn: Int,
        val x: Long,
        val vx: Long,
        val vy: Long,
        /** False while only the striker is being positioned. */
        val pulling: Boolean,
    ) : Msg()

    /** The striker was released. Both devices simulate from this. */
    @Serializable
    @SerialName("shot")
    class Shot(val board: Int, val turn: Int, val x: Long, val vx: Long, val vy: Long) : Msg()

    /** The shooter's settled board, to check the receiver's own replay against. */
    @Serializable
    @SerialName("result")
    class Result(val state: StateDto, val hash: Long) : Msg()

    /**
     * Sent by both sides on every connect, so a stale device can catch up.
     * [v] is the sender's [carrom.core.sim.SIM_VERSION]; builds from before
     * that existed do not send it, and read as version 1. [name] is what the
     * sender calls themselves, and [caps] what else their build can do, as
     * the bits in [Caps].
     */
    @Serializable
    @SerialName("sync")
    class Sync(
        val state: StateDto,
        val hash: Long,
        val wantsRematch: Boolean,
        val v: Int = 1,
        val name: String = "",
        val caps: Int = 0,
    ) : Msg()

    /** Asks for, or agrees to, another board after [board]. */
    @Serializable
    @SerialName("rematch")
    class Rematch(val board: Int) : Msg()

    /** The sender has left the game and is not coming back to it. */
    @Serializable
    @SerialName("leave")
    class Leave(val board: Int = 0) : Msg()

    /** The host will not let the receiver in, or not any more. */
    @Serializable
    @SerialName("refused")
    class Refused(val why: Refusal) : Msg()

    // What follows is only sent to a build that has said in its [Sync] that
    // it knows what to do with it. See carrom.core.match.Talk.

    /** Some words. [ref] is a number the sender made up, the same if it has to be sent again. */
    @Serializable
    @SerialName("say")
    class Say(val ref: Int, val text: String) : Msg()

    /** One piece of a voice note. The whole of it is one line of the chat, numbered [ref]. */
    @Serializable
    @SerialName("note")
    class Note(val ref: Int, val piece: Piece) : Msg()

    /** Piece [n] of the note numbered [ref] has arrived, and there is room on the line for another. */
    @Serializable
    @SerialName("got")
    class Got(val ref: Int, val n: Int) : Msg()

    /** The line or note numbered [ref] has arrived, and need not be sent again. */
    @Serializable
    @SerialName("heard")
    class Heard(val ref: Int) : Msg()

    /** [face] is the position of [emoji] in [Emoji.OLD], for a build that knows no other, or -1. See [Emoji.read]. */
    @Serializable
    @SerialName("react")
    class React(val face: Int, val emoji: String = "") : Msg()

    /** The sender's app has just been started and holds nothing of what was said in this match. */
    @Serializable
    @SerialName("recall")
    class Recall : Msg()

    /** The answer to [Recall]: what the sender still has, oldest first, but for what is on its way anyhow. */
    @Serializable
    @SerialName("past")
    class Past(val lines: List<PastLine>) : Msg()

    /** Asks for piece [n] of the sound of an old note. Whose it was is said by [mine], as the sender sees it. */
    @Serializable
    @SerialName("fetch")
    class Fetch(val mine: Boolean, val ref: Int, val n: Int) : Msg()

    /** The answer to [Fetch], or no [piece] if the sound is gone. */
    @Serializable
    @SerialName("sound")
    class Sound(val mine: Boolean, val ref: Int, val piece: Piece? = null) : Msg()
}

/** Something said earlier, by the sender of this if it is [mine]. [note] is the length of a voice note in milliseconds, or 0. */
@Serializable
class PastLine(val mine: Boolean, val ref: Int, val text: String, val note: Int = 0)

/** Why a host turns a caller away for good. */
@Serializable
enum class Refusal {
    /** Somebody else holds the other seat. */
    FULL,

    /** The game the caller was in is over: the host left it, or has started another. */
    ENDED,
}

/** What a build can do beyond playing, told to the other side in [Msg.Sync]. Builds before 0.6.0 say none. */
object Caps {
    const val NONE = 0

    /** Shows words and faces. */
    const val TALK = 1

    /** Plays voice notes. */
    const val VOICE = 2

    /** Shows any emoji as a reaction. Without it, only those in [Emoji.OLD]. */
    const val EMOJI = 4

    /** Gives back what was said to a phone whose app was closed. */
    const val HISTORY = 8

    const val ALL = TALK or VOICE or EMOJI or HISTORY
}

object Names {
    const val MAX = 12

    /** A name fit to show, whatever was sent. Empty if nothing is left of it. */
    fun clean(text: String): String {
        val plain = text.filterNot { it.isISOControl() || it.category in UNSEEN }.trim()
        var cut = plain.take(MAX)
        // Do not cut an emoji in half.
        if (cut.isNotEmpty() && cut.last().isHighSurrogate()) cut = cut.dropLast(1)
        return cut.trim()
    }

    // Direction overrides, zero-width characters and line separators.
    private val UNSEEN = setOf(CharCategory.FORMAT, CharCategory.LINE_SEPARATOR, CharCategory.PARAGRAPH_SEPARATOR)
}

object Protocol {
    val json = Json {
        ignoreUnknownKeys = true
        classDiscriminator = "t"
    }

    fun encode(msg: Msg): ByteArray = json.encodeToString(Msg.serializer(), msg).encodeToByteArray()

    /** Null for anything that does not parse. */
    fun decode(frame: ByteArray): Msg? = try {
        json.decodeFromString(Msg.serializer(), frame.decodeToString())
    } catch (_: Exception) {
        null
    }

    fun encodeState(state: GameState): String = json.encodeToString(StateDto.serializer(), state.toDto())

    fun decodeState(text: String): GameState? = try {
        json.decodeFromString(StateDto.serializer(), text).toState()
    } catch (_: Exception) {
        null
    }
}
