package carrom.core.rules

import carrom.core.sim.BLACK
import carrom.core.sim.COINS_PER_SIDE
import carrom.core.sim.COIN_COUNT
import carrom.core.sim.NOBODY
import carrom.core.sim.WHITE
import carrom.core.sim.ownerOf

/** The queen is on the board, or back on it after a failed cover. */
const val QUEEN_ON_BOARD = 0

/** Pocketed by [GameState.queenOwner], who must cover it with the next shot. */
const val QUEEN_PENDING = 1

/** Pocketed and covered by [GameState.queenOwner]. */
const val QUEEN_COVERED = 2

/** The two people playing. Colours swap between boards; seats do not. */
const val SEAT_HOST = 0
const val SEAT_GUEST = 1

/**
 * Everything about a match between shots: where the coins rest, whose turn it
 * is, and the score. This is what the two devices must agree on, what gets
 * saved, and what [hash] covers.
 *
 * Players inside a board are colours ([WHITE], [BLACK]). White always breaks,
 * and the break alternates, so the seats swap colours every board.
 */
class GameState(val matchId: Long) {
    val x = DoubleArray(COIN_COUNT)
    val y = DoubleArray(COIN_COUNT)
    val pocketed = BooleanArray(COIN_COUNT)

    /** Boards played in this match, starting at 1. */
    var board = 1

    /** Shots settled on this board. */
    var turn = 0

    /** The colour to shoot next. */
    var toMove = WHITE

    var queen = QUEEN_ON_BOARD
    var queenOwner = NOBODY

    /** Penalty coins each colour still owes because it had none down to give back. */
    val due = IntArray(2)

    /** The colour that won this board, or [NOBODY] while it is in play. */
    var winner = NOBODY

    /** Points the winner took from this board. */
    var lastPoints = 0

    /** Running score for the session, by seat. */
    val points = IntArray(2)

    val isOver: Boolean get() = winner != NOBODY

    /** The seat playing white on this board: the host on odd boards. */
    val whiteSeat: Int get() = (board - 1) % 2

    fun seatOf(colour: Int): Int = if (colour == WHITE) whiteSeat else 1 - whiteSeat

    fun colourOf(seat: Int): Int = if (seat == whiteSeat) WHITE else BLACK

    /** Coins of [colour] still on the board. */
    fun onBoard(colour: Int): Int {
        var n = 0
        for (i in 0 until COIN_COUNT) if (!pocketed[i] && ownerOf(i) == colour) n++
        return n
    }

    /** Coins of [colour] that are pocketed. */
    fun down(colour: Int): Int = COINS_PER_SIDE - onBoard(colour)

    fun copy(): GameState {
        val c = GameState(matchId)
        c.copyFrom(this)
        return c
    }

    fun copyFrom(o: GameState) {
        o.x.copyInto(x)
        o.y.copyInto(y)
        o.pocketed.copyInto(pocketed)
        board = o.board
        turn = o.turn
        toMove = o.toMove
        queen = o.queen
        queenOwner = o.queenOwner
        o.due.copyInto(due)
        winner = o.winner
        lastPoints = o.lastPoints
        o.points.copyInto(points)
    }

    /**
     * FNV-1a over every field, using the raw bits of each position. Two
     * devices compare this after every shot; any difference at all shows up.
     */
    fun hash(): Long {
        var h = FNV_OFFSET
        fun mix(v: Long) {
            var s = v
            for (b in 0 until 8) {
                h = (h xor (s and 0xff)) * FNV_PRIME
                s = s ushr 8
            }
        }
        mix(matchId)
        mix(board.toLong())
        mix(turn.toLong())
        mix(toMove.toLong())
        mix(queen.toLong())
        mix(queenOwner.toLong())
        mix(due[0].toLong())
        mix(due[1].toLong())
        mix(winner.toLong())
        mix(lastPoints.toLong())
        mix(points[0].toLong())
        mix(points[1].toLong())
        for (i in 0 until COIN_COUNT) {
            if (pocketed[i]) {
                mix(1L)
            } else {
                mix(0L)
                mix(x[i].toRawBits())
                mix(y[i].toRawBits())
            }
        }
        return h
    }

    private companion object {
        const val FNV_OFFSET = -3750763034362895579L // 0xcbf29ce484222325
        const val FNV_PRIME = 1099511628211L
    }
}
