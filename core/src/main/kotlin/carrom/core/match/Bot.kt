package carrom.core.match

import carrom.core.rules.GameState
import carrom.core.rules.QUEEN_COVERED
import carrom.core.rules.QueenEvent
import carrom.core.rules.Rules
import carrom.core.rules.ShotSummary
import carrom.core.sim.BASELINE_HALF_LENGTH
import carrom.core.sim.COIN_COUNT
import carrom.core.sim.COIN_RADIUS
import carrom.core.sim.MAX_SHOT_SPEED
import carrom.core.sim.NOBODY
import carrom.core.sim.POCKET_CENTRE
import carrom.core.sim.QUEEN
import carrom.core.sim.STRIKER_RADIUS
import carrom.core.sim.WHITE
import carrom.core.sim.World
import carrom.core.sim.baselineY
import carrom.core.sim.opponentOf
import carrom.core.sim.ownerOf
import kotlin.math.sqrt

/** Where the striker starts and the velocity it leaves with. */
class ShotInput(val strikerX: Double, val vx: Double, val vy: Double)

/**
 * SplitMix64. Whole-number arithmetic only, so a seed gives the same sequence
 * on every device.
 */
class Rng(seed: Long) {
    private var s = seed

    fun nextLong(): Long {
        s += GAMMA
        var z = s
        z = (z xor (z ushr 30)) * MIX_1
        z = (z xor (z ushr 27)) * MIX_2
        return z xor (z ushr 31)
    }

    /** Uniform in [0, 1). */
    fun nextDouble(): Double = (nextLong() ushr 11).toDouble() * (1.0 / 9007199254740992.0)

    fun nextInt(bound: Int): Int = ((nextLong() ushr 33) % bound).toInt()

    private companion object {
        val GAMMA = 0x9E3779B97F4A7C15uL.toLong()
        val MIX_1 = 0xBF58476D1CE4E5B9uL.toLong()
        val MIX_2 = 0x94D049BB133111EBuL.toLong()
    }
}

/**
 * Shots chosen by program rather than by a finger: random ones to exercise the
 * simulation, and searched ones that play a board to its end. Used by the
 * tests and by the automatic two-device check, not offered to players.
 */
object Bot {

    /** A legal shot with a random striker spot, direction and speed. */
    fun randomShot(state: GameState, rng: Rng): ShotInput {
        val player = state.toMove
        val forward = if (player == WHITE) 1.0 else -1.0
        val sx = Rules.nearestStrikerSpot(state, player, (rng.nextDouble() * 2.0 - 1.0) * BASELINE_HALF_LENGTH)
        val sy = baselineY(player)

        var dx: Double
        var dy: Double
        val target = if (rng.nextDouble() < 0.7) randomCoin(state, rng) else -1
        if (target >= 0) {
            dx = state.x[target] + (rng.nextDouble() - 0.5) * 3.0 - sx
            dy = state.y[target] + (rng.nextDouble() - 0.5) * 3.0 - sy
        } else {
            dx = rng.nextDouble() * 2.0 - 1.0
            dy = forward * (0.15 + rng.nextDouble())
        }
        return towards(sx, dx, dy, forward, 150.0 + rng.nextDouble() * 300.0)
    }

    /**
     * The best of [tries] candidate shots, each judged by simulating it. Half
     * the candidates aim one of the player's coins at a pocket; the rest are
     * random.
     */
    fun bestShot(state: GameState, rng: Rng, tries: Int = 12): ShotInput {
        val player = state.toMove
        val world = World()
        var best: ShotInput? = null
        var bestScore = 0.0
        for (n in 0 until tries) {
            val candidate = (if (n % 2 == 0) pottingShot(state, rng) else null) ?: randomShot(state, rng)
            if (!Rules.isLegalShot(state, player, candidate.strikerX, candidate.vx, candidate.vy)) continue
            world.load(state.x, state.y, state.pocketed)
            world.launch(player, candidate.strikerX, candidate.vx, candidate.vy)
            world.runToRest()
            val after = state.copy()
            val score = score(Rules.resolve(after, world), after, player)
            if (best == null || score > bestScore) {
                best = candidate
                bestScore = score
            }
        }
        return best ?: randomShot(state, rng)
    }

    /** Aim a coin the player wants down at a pocket, by the ghost-ball method. */
    private fun pottingShot(state: GameState, rng: Rng): ShotInput? {
        val player = state.toMove
        val forward = if (player == WHITE) 1.0 else -1.0
        val sy = baselineY(player)

        // Go for the queen when it is there to take, otherwise one of our own.
        val wantQueen = !state.pocketed[QUEEN] && state.down(player) > 0 && rng.nextDouble() < 0.35
        val coin = if (wantQueen) QUEEN else randomCoin(state, rng, player)
        if (coin < 0) return null

        val pocketX = if (rng.nextDouble() < 0.5) POCKET_CENTRE else -POCKET_CENTRE
        val pocketY = if (rng.nextDouble() < 0.6) forward * POCKET_CENTRE else -forward * POCKET_CENTRE
        var ux = pocketX - state.x[coin]
        var uy = pocketY - state.y[coin]
        val toPocket = sqrt(ux * ux + uy * uy)
        if (toPocket == 0.0) return null
        ux /= toPocket
        uy /= toPocket

        // The striker has to arrive where it would touch the coin from behind.
        val contact = STRIKER_RADIUS + COIN_RADIUS
        val ghostX = state.x[coin] - ux * contact
        val ghostY = state.y[coin] - uy * contact

        // Start from the spot most nearly in line with the shot.
        val along = if (uy != 0.0) ghostX - ux * ((ghostY - sy) / uy) else ghostX
        val jitter = (rng.nextDouble() - 0.5) * 6.0
        val sx = Rules.nearestStrikerSpot(state, player, along + jitter)

        val dx = ghostX - sx
        val dy = ghostY - sy
        if (dy * forward <= 0.5) return null
        return towards(sx, dx, dy, forward, 220.0 + rng.nextDouble() * 230.0)
    }

    private fun towards(sx: Double, dx: Double, dy: Double, forward: Double, speed: Double): ShotInput {
        var ax = dx
        var ay = dy
        // Keep a clear forward component so the shot is always legal.
        val sideways = if (ax < 0.0) -ax else ax
        if (ay * forward < 0.1 * sideways + 0.01) ay = forward * (0.1 * sideways + 0.01)
        val length = sqrt(ax * ax + ay * ay)
        ax /= length
        ay /= length
        val v = if (speed > MAX_SHOT_SPEED) MAX_SHOT_SPEED else speed
        return ShotInput(sx, ax * v, ay * v)
    }

    /** A coin still on the board, of [colour] if given, else any. Minus one if none. */
    private fun randomCoin(state: GameState, rng: Rng, colour: Int = NOBODY): Int {
        var count = 0
        for (i in 0 until COIN_COUNT) {
            if (!state.pocketed[i] && (colour == NOBODY || ownerOf(i) == colour)) count++
        }
        if (count == 0) return -1
        var pick = rng.nextInt(count)
        for (i in 0 until COIN_COUNT) {
            if (!state.pocketed[i] && (colour == NOBODY || ownerOf(i) == colour)) {
                if (pick == 0) return i
                pick--
            }
        }
        return -1
    }

    private fun score(summary: ShotSummary, after: GameState, player: Int): Double {
        if (summary.winner == player) return 1000.0
        if (summary.winner == opponentOf(player)) return -1000.0
        var s = 0.0
        s += 10.0 * summary.ownPocketed
        s -= 5.0 * summary.opponentPocketed
        if (summary.foul) s -= 25.0
        if (summary.lastCoinFoul) s -= 25.0
        when (summary.queen) {
            QueenEvent.COVERED -> s += 30.0
            QueenEvent.POCKETED -> s += 8.0
            QueenEvent.RETURNED -> s -= 8.0
            QueenEvent.NONE -> {}
        }
        // With the queen uncovered, sinking down to the last coin is a trap.
        if (after.queen != QUEEN_COVERED && after.onBoard(player) == 1) s -= 6.0
        if (summary.keptTurn) s += 2.0
        return s
    }
}
