package carrom.core.rules

import carrom.core.sim.BASELINE_HALF_LENGTH
import carrom.core.sim.COINS_PER_SIDE
import carrom.core.sim.COIN_COUNT
import carrom.core.sim.COIN_RADIUS
import carrom.core.sim.HALF_BOARD
import carrom.core.sim.MAX_SHOT_SPEED
import carrom.core.sim.MIN_SHOT_SPEED
import carrom.core.sim.NOBODY
import carrom.core.sim.QUEEN
import carrom.core.sim.STRIKER
import carrom.core.sim.STRIKER_RADIUS
import carrom.core.sim.WHITE
import carrom.core.sim.World
import carrom.core.sim.baselineY
import carrom.core.sim.opponentOf
import carrom.core.sim.ownerOf
import kotlin.math.sqrt

/** What a shot did, for the screen to describe. The state itself holds the result. */
class ShotSummary(
    val shooter: Int,
    val ownPocketed: Int,
    val opponentPocketed: Int,
    val queen: QueenEvent,
    /** The striker went down. */
    val foul: Boolean,
    /** The shooter sank their last coin with the queen still on the board. */
    val lastCoinFoul: Boolean,
    val keptTurn: Boolean,
    /** Coins put back on the board, including the queen if it returned. */
    val returned: List<Int>,
    val winner: Int,
    val points: Int,
)

enum class QueenEvent { NONE, POCKETED, COVERED, RETURNED }

/**
 * Two-player carrom, simplified where house rules differ.
 *
 * - Pocket one of your own coins and you shoot again.
 * - An opponent's coin you pocket stays down and counts for them.
 * - After pocketing the queen you must pocket one of your own on the same shot
 *   or your next one, or the queen goes back to the centre.
 * - Pocketing the striker is a foul: the turn ends, your coins from that shot
 *   come back, and so does one more as a penalty (owed if you have none down).
 * - Sinking your last coin while the queen is on the board is a foul: that
 *   coin and a penalty coin come back.
 * - The board ends when one colour has all nine down and the queen is covered.
 *
 * Everything here is computed independently on both devices from the same
 * inputs, so it follows the same arithmetic restrictions as the simulation.
 */
object Rules {

    fun newMatch(matchId: Long): GameState {
        val s = GameState(matchId)
        rack(s)
        return s
    }

    /** The board after [finished], with the break passing to the other seat. */
    fun nextBoard(finished: GameState): GameState {
        val s = GameState(finished.matchId)
        finished.points.copyInto(s.points)
        s.board = finished.board + 1
        rack(s)
        return s
    }

    private fun rack(s: GameState) {
        for (i in 0 until COIN_COUNT) {
            s.x[i] = RACK_X[i]
            s.y[i] = RACK_Y[i]
            s.pocketed[i] = false
        }
        s.turn = 0
        s.toMove = WHITE
        s.queen = QUEEN_ON_BOARD
        s.queenOwner = NOBODY
        s.due[0] = 0
        s.due[1] = 0
        s.winner = NOBODY
        s.lastPoints = 0
    }

    /** True if the striker can sit at [strikerX] on [player]'s baseline. */
    fun strikerFits(state: GameState, player: Int, strikerX: Double): Boolean {
        if (!(strikerX >= -BASELINE_HALF_LENGTH && strikerX <= BASELINE_HALF_LENGTH)) return false
        val sy = baselineY(player)
        val reach = STRIKER_RADIUS + COIN_RADIUS
        for (i in 0 until COIN_COUNT) {
            if (state.pocketed[i]) continue
            val dx = state.x[i] - strikerX
            val dy = state.y[i] - sy
            if (dx * dx + dy * dy < reach * reach) return false
        }
        return true
    }

    /**
     * The free spot on the baseline closest to [wanted]. Only the shooter's
     * device calls this; the spot it picks is sent with the shot.
     */
    fun nearestStrikerSpot(state: GameState, player: Int, wanted: Double): Double {
        val start = wanted.coerceIn(-BASELINE_HALF_LENGTH, BASELINE_HALF_LENGTH)
        if (strikerFits(state, player, start)) return start
        var offset = STRIKER_SCAN_STEP
        while (offset <= 2.0 * BASELINE_HALF_LENGTH) {
            if (strikerFits(state, player, start - offset)) return start - offset
            if (strikerFits(state, player, start + offset)) return start + offset
            offset += STRIKER_SCAN_STEP
        }
        return start
    }

    fun isLegalShot(state: GameState, player: Int, strikerX: Double, vx: Double, vy: Double): Boolean {
        if (state.isOver || state.toMove != player) return false
        if (strikerX != strikerX || vx != vx || vy != vy) return false // NaN
        if (!strikerFits(state, player, strikerX)) return false
        // The striker has to leave the baseline towards the far side.
        val forward = if (player == WHITE) vy else -vy
        if (!(forward > 0.0)) return false
        val speedSq = vx * vx + vy * vy
        return speedSq >= MIN_SHOT_SPEED * MIN_SHOT_SPEED * (1.0 - SPEED_TOLERANCE) &&
            speedSq <= MAX_SHOT_SPEED * MAX_SHOT_SPEED * (1.0 + SPEED_TOLERANCE)
    }

    /**
     * Apply the outcome of a shot that has come to rest in [world] to [state],
     * which must be the state the shot started from.
     */
    fun resolve(state: GameState, world: World): ShotSummary {
        val shooter = state.toMove
        val other = opponentOf(shooter)

        var foul = false
        var queenNow = false
        val ownNow = ArrayList<Int>()
        val otherNow = ArrayList<Int>()
        for (k in 0 until world.pocketedCount) {
            val body = world.pocketed[k]
            when {
                body == STRIKER -> foul = true
                body == QUEEN -> queenNow = true
                ownerOf(body) == shooter -> ownNow.add(body)
                else -> otherNow.add(body)
            }
        }
        for (i in 0 until COIN_COUNT) {
            if (world.live[i]) {
                state.x[i] = world.x[i]
                state.y[i] = world.y[i]
                state.pocketed[i] = false
            } else {
                state.x[i] = 0.0
                state.y[i] = 0.0
                state.pocketed[i] = true
            }
        }

        val returning = ArrayList<Int>()
        var keepTurn = false
        var penalty = 0
        var queenEvent = QueenEvent.NONE

        if (foul) {
            returning.addAll(ownNow)
            penalty = 1
            if (queenNow) {
                returning.add(QUEEN)
                queenEvent = QueenEvent.RETURNED
            } else if (state.queen == QUEEN_PENDING) {
                returning.add(QUEEN)
                state.queen = QUEEN_ON_BOARD
                state.queenOwner = NOBODY
                queenEvent = QueenEvent.RETURNED
            }
        } else {
            if (state.queen == QUEEN_PENDING) {
                // This was the cover shot.
                if (ownNow.isNotEmpty()) {
                    state.queen = QUEEN_COVERED
                    queenEvent = QueenEvent.COVERED
                } else {
                    returning.add(QUEEN)
                    state.queen = QUEEN_ON_BOARD
                    state.queenOwner = NOBODY
                    queenEvent = QueenEvent.RETURNED
                }
            } else if (queenNow) {
                state.queenOwner = shooter
                if (ownNow.isNotEmpty()) {
                    state.queen = QUEEN_COVERED
                    queenEvent = QueenEvent.COVERED
                } else {
                    state.queen = QUEEN_PENDING
                    queenEvent = QueenEvent.POCKETED
                    keepTurn = true
                }
            }
            if (ownNow.isNotEmpty()) keepTurn = true
        }

        fun remaining(colour: Int): Int {
            var n = state.onBoard(colour)
            for (c in returning) if (ownerOf(c) == colour) n++
            return n
        }

        // A colour cannot finish while the queen is uncovered.
        var lastCoinFoul = false
        if (!foul && remaining(shooter) == 0 && state.queen != QUEEN_COVERED && ownNow.isNotEmpty()) {
            returning.add(ownNow[ownNow.size - 1])
            penalty++
            keepTurn = false
            lastCoinFoul = true
        }
        if (remaining(other) == 0 && state.queen != QUEEN_COVERED && otherNow.isNotEmpty()) {
            returning.add(otherNow[otherNow.size - 1])
        }

        // Penalty coins, including any owed from earlier, lowest number first.
        state.due[shooter] += penalty
        payDues(state, shooter, returning)
        payDues(state, other, returning)

        // Back to the centre: queen first, then by coin number.
        val order = returning.sortedBy { if (it == QUEEN) -1 else it }
        for (coin in order) placeAtCentre(state, coin)

        var winner = NOBODY
        if (state.queen == QUEEN_COVERED) {
            if (state.onBoard(shooter) == 0) {
                winner = shooter
            } else if (state.onBoard(other) == 0) {
                winner = other
            }
        }
        var points = 0
        if (winner != NOBODY) {
            points = state.onBoard(opponentOf(winner)) + if (state.queenOwner == winner) QUEEN_POINTS else 0
            state.winner = winner
            state.lastPoints = points
            state.points[state.seatOf(winner)] += points
        } else {
            state.toMove = if (keepTurn) shooter else other
        }
        state.turn++

        return ShotSummary(
            shooter = shooter,
            ownPocketed = ownNow.size,
            opponentPocketed = otherNow.size,
            queen = queenEvent,
            foul = foul,
            lastCoinFoul = lastCoinFoul,
            keptTurn = winner == NOBODY && keepTurn,
            returned = order,
            winner = winner,
            points = points,
        )
    }

    private fun payDues(state: GameState, colour: Int, returning: MutableList<Int>) {
        while (state.due[colour] > 0) {
            var coin = -1
            for (i in 0 until COIN_COUNT) {
                if (state.pocketed[i] && ownerOf(i) == colour && !returning.contains(i)) {
                    coin = i
                    break
                }
            }
            if (coin < 0) return
            returning.add(coin)
            state.due[colour]--
        }
    }

    /** Put [coin] on the first centre spot that no other coin overlaps. */
    private fun placeAtCentre(state: GameState, coin: Int) {
        val reach = 2.0 * COIN_RADIUS
        var chosen = 0
        for (s in SPOT_X.indices) {
            var free = true
            for (i in 0 until COIN_COUNT) {
                if (i == coin || state.pocketed[i]) continue
                val dx = state.x[i] - SPOT_X[s]
                val dy = state.y[i] - SPOT_Y[s]
                if (dx * dx + dy * dy < reach * reach) {
                    free = false
                    break
                }
            }
            if (free) {
                chosen = s
                break
            }
        }
        state.x[coin] = SPOT_X[chosen]
        state.y[coin] = SPOT_Y[chosen]
        state.pocketed[coin] = false
    }

    const val QUEEN_POINTS = 3
    private const val SPEED_TOLERANCE = 1e-9
    private const val STRIKER_SCAN_STEP = 0.25

    // Both layouts below sit on a triangular lattice, built with nothing but
    // multiplication and one square root so every device gets the same bits.
    private val ROW = sqrt(3.0) / 2.0
    private val RING_DIRS_Q = intArrayOf(1, 1, 0, -1, -1, 0)
    private val RING_DIRS_R = intArrayOf(0, -1, -1, 0, 1, 1)

    /** Lattice cells of ring [k] around the centre, walked in a fixed order. */
    private fun ring(k: Int): List<IntArray> {
        if (k == 0) return listOf(intArrayOf(0, 0))
        val cells = ArrayList<IntArray>(6 * k)
        var q = -k
        var r = k
        for (side in 0 until 6) {
            for (step in 0 until k) {
                cells.add(intArrayOf(q, r))
                q += RING_DIRS_Q[side]
                r += RING_DIRS_R[side]
            }
        }
        return cells
    }

    // Turned so that one arm of the lattice points straight up the board.
    private fun cellX(q: Int, r: Int, spacing: Double): Double = -(spacing * ROW * r)
    private fun cellY(q: Int, r: Int, spacing: Double): Double = spacing * (q + r / 2.0)

    private val RACK_X = DoubleArray(COIN_COUNT)
    private val RACK_Y = DoubleArray(COIN_COUNT)
    private val SPOT_X: DoubleArray
    private val SPOT_Y: DoubleArray

    init {
        // Opening layout: queen in the middle, six coins around her alternating
        // colour, then twelve more with white on the corners of the hexagon.
        // The whites form a Y from the centre.
        val spacing = 2.0 * COIN_RADIUS + 0.04
        RACK_X[QUEEN] = 0.0
        RACK_Y[QUEEN] = 0.0
        var white = 0
        var black = COINS_PER_SIDE
        for ((n, cell) in ring(1).withIndex()) {
            val id = if (n % 2 == 0) white++ else black++
            RACK_X[id] = cellX(cell[0], cell[1], spacing)
            RACK_Y[id] = cellY(cell[0], cell[1], spacing)
        }
        for ((n, cell) in ring(2).withIndex()) {
            val id = if (n % 2 == 0) white++ else black++
            RACK_X[id] = cellX(cell[0], cell[1], spacing)
            RACK_Y[id] = cellY(cell[0], cell[1], spacing)
        }

        // Where returned coins go: the centre, then outwards ring by ring.
        val spotSpacing = 2.0 * COIN_RADIUS + 0.1
        val xs = ArrayList<Double>()
        val ys = ArrayList<Double>()
        for (k in 0..6) {
            for (cell in ring(k)) {
                xs.add(cellX(cell[0], cell[1], spotSpacing))
                ys.add(cellY(cell[0], cell[1], spotSpacing))
            }
        }
        SPOT_X = xs.toDoubleArray()
        SPOT_Y = ys.toDoubleArray()
        check(SPOT_X.all { it > -HALF_BOARD && it < HALF_BOARD })
    }
}
