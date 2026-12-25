package app.carrom.p2p.game

import carrom.core.rules.GameState
import carrom.core.rules.Rules
import carrom.core.sim.COINS_PER_SIDE
import carrom.core.sim.COIN_COUNT
import carrom.core.sim.COIN_RADIUS
import carrom.core.sim.POCKET_CENTRE
import carrom.core.sim.QUEEN as THE_QUEEN
import carrom.core.sim.STRIKER_RADIUS
import carrom.core.sim.WHITE
import carrom.core.sim.baselineY
import kotlin.math.sqrt

/** Where the striker is put, and how far back and which way the finger draws it, in centimetres. */
class Pull(val strikerX: Double, val x: Double, val y: Double)

/**
 * One rule shown by a shot or two on a real board. Only the finger is
 * scripted: where the men go is worked out by the same simulation and the
 * same rules as in a game, so a lesson cannot show what a game would not do.
 * White plays, from the near side.
 */
enum class Lesson(val says: String) {
    SHOT("Pull back and let go. The striker flies the other way, harder the further you pulled."),
    AGAIN("Pocket one of your own and you shoot again."),
    QUEEN("Pocket the queen, then one of your own to cover her. Both go to your tray."),
    FOUL("Pocket the striker and it is a foul. The coin that went down with it comes back, and one more with it.");

    /** The board as the lesson finds it. */
    fun before(): GameState = when (this) {
        SHOT -> Rules.newMatch(1L)
        AGAIN -> board(
            white = listOf(26.0 to 26.0, -15.0 to 9.0, -6.0 to -11.0, 3.0 to 21.0),
            black = listOf(-24.0 to 22.0, 12.0 to 3.0, -27.0 to -6.0, -4.0 to 30.0),
            queen = 0.0 to 0.0,
        )
        QUEEN -> board(
            white = listOf(26.0 to 26.0, 8.0 to 6.0, -12.0 to -9.0),
            black = listOf(2.0 to 27.0, 6.0 to -14.0, -27.0 to 4.0, -3.0 to 12.0),
            queen = -26.0 to 26.0,
        )
        FOUL -> board(
            white = listOf(FOUL_COIN, -16.0 to 12.0, 3.0 to -9.0, -8.0 to 26.0),
            black = listOf(-25.0 to -3.0, 9.0 to 18.0, -2.0 to 6.0),
            queen = -20.0 to 27.0,
        )
    }

    /** What the finger does, one shot after another. */
    val pulls: List<Pull>
        get() = when (this) {
            SHOT -> listOf(Pull(4.0, 3.2, -20.0))
            AGAIN -> listOf(cut(18.0, 26.0 to 26.0, 1, 15.5))
            QUEEN -> listOf(cut(-18.0, -26.0 to 26.0, -1, 15.5), cut(18.0, 26.0 to 26.0, 1, 15.5))
            FOUL -> listOf(cut(FOUL_FROM, FOUL_COIN, 1, 22.0))
        }

    private companion object {
        /** The striker starts here and the coin lies on its way to the corner, so the one follows the other in. */
        const val FOUL_FROM = 14.0
        val FOUL_COIN: Pair<Double, Double> = run {
            val dx = POCKET_CENTRE - FOUL_FROM
            val dy = POCKET_CENTRE - baselineY(WHITE)
            val far = sqrt(dx * dx + dy * dy)
            POCKET_CENTRE - 12.0 * dx / far to POCKET_CENTRE - 12.0 * dy / far
        }

        /** A board part way through: the men named are on it, and the rest of each colour are in the trays. */
        fun board(white: List<Pair<Double, Double>>, black: List<Pair<Double, Double>>, queen: Pair<Double, Double>): GameState {
            val s = Rules.newMatch(1L)
            for (i in 0 until COIN_COUNT) s.pocketed[i] = true
            fun put(body: Int, at: Pair<Double, Double>) {
                s.x[body] = at.first
                s.y[body] = at.second
                s.pocketed[body] = false
            }
            white.forEachIndexed { k, at -> put(k, at) }
            black.forEachIndexed { k, at -> put(COINS_PER_SIDE + k, at) }
            put(THE_QUEEN, queen)
            s.turn = 2 * (COINS_PER_SIDE - white.size)
            s.toMove = WHITE
            return s
        }

        /**
         * The pull that sends the coin at [coin] into the far corner on the
         * side [side] (1 for the right, -1 for the left) with the striker
         * starting at [from]: the striker has to arrive touching the coin at
         * the point straight across it from the pocket.
         */
        fun cut(from: Double, coin: Pair<Double, Double>, side: Int, length: Double): Pull {
            val px = side * POCKET_CENTRE
            val py = POCKET_CENTRE
            val away = sqrt((px - coin.first) * (px - coin.first) + (py - coin.second) * (py - coin.second))
            val reach = STRIKER_RADIUS + COIN_RADIUS
            val gx = coin.first - (px - coin.first) / away * reach
            val gy = coin.second - (py - coin.second) / away * reach
            val dx = gx - from
            val dy = gy - baselineY(WHITE)
            val far = sqrt(dx * dx + dy * dy)
            return Pull(from, -dx / far * length, -dy / far * length)
        }
    }
}
