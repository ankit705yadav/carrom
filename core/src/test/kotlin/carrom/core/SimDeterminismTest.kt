package carrom.core

import carrom.core.match.Bot
import carrom.core.match.DeterminismCheck
import carrom.core.match.Rng
import carrom.core.rules.Rules
import carrom.core.sim.COIN_COUNT
import carrom.core.sim.COIN_RADIUS
import carrom.core.sim.HALF_BOARD
import carrom.core.sim.MAX_SHOT_STEPS
import carrom.core.sim.STEPS_PER_SECOND
import carrom.core.sim.World
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SimDeterminismTest {

    @Test
    fun sameShotsGiveSameBoardAfterEveryShot() {
        val first = ArrayList<Long>()
        val second = ArrayList<Long>()
        val a = DeterminismCheck.run { _, h -> first.add(h) }
        val b = DeterminismCheck.run { _, h -> second.add(h) }
        assertEquals(DeterminismCheck.SHOTS, first.size)
        assertEquals(first, second)
        assertEquals(a, b)
    }

    @Test
    fun matchesGoldenValue() {
        val actual = DeterminismCheck.run()
        assertEquals(
            "The simulation or rules changed. If that was intended, set DeterminismCheck.GOLDEN to ${actual}L",
            DeterminismCheck.GOLDEN,
            actual,
        )
    }

    @Test
    fun aDifferentSeedGivesADifferentResult() {
        assertTrue(DeterminismCheck.run(shots = 20, seed = 1L) != DeterminismCheck.run(shots = 20, seed = 2L))
    }

    /** Every shot comes to rest in reasonable time with the coins on the board and apart. */
    @Test
    fun shotsSettleCleanly() {
        val rng = Rng(7L)
        val world = World()
        var state = Rules.newMatch(1L)
        var longest = 0
        var totalSteps = 0L
        var boards = 0
        var pocketed = 0
        val shots = 400
        for (n in 0 until shots) {
            if (state.isOver) {
                state = Rules.nextBoard(state)
                boards++
            }
            val shot = Bot.randomShot(state, rng)
            world.load(state.x, state.y, state.pocketed)
            world.launch(state.toMove, shot.strikerX, shot.vx, shot.vy)
            world.runToRest()
            assertTrue("shot $n hit the step limit", world.steps < MAX_SHOT_STEPS)
            if (world.steps > longest) longest = world.steps
            totalSteps += world.steps
            pocketed += world.pocketedCount
            Rules.resolve(state, world)

            val limit = HALF_BOARD - COIN_RADIUS
            for (i in 0 until COIN_COUNT) {
                if (state.pocketed[i]) continue
                assertTrue("coin $i off the board after shot $n", state.x[i] in -limit..limit && state.y[i] in -limit..limit)
                for (j in i + 1 until COIN_COUNT) {
                    if (state.pocketed[j]) continue
                    val dx = state.x[i] - state.x[j]
                    val dy = state.y[i] - state.y[j]
                    val gap = Math.sqrt(dx * dx + dy * dy) - 2.0 * COIN_RADIUS
                    assertTrue("coins $i and $j overlap by ${-gap} after shot $n", gap > -1e-6)
                }
            }
        }
        val mean = totalSteps.toDouble() / shots / STEPS_PER_SECOND
        assertTrue("shots take $mean s on average to settle", mean in 1.3..2.5)
        assertTrue("a shot took ${longest.toDouble() / STEPS_PER_SECOND} s to settle", longest < 6 * STEPS_PER_SECOND)
        println(
            "shotsSettleCleanly: $shots shots, mean ${"%.2f".format(totalSteps.toDouble() / shots / STEPS_PER_SECOND)}s, " +
                "longest ${"%.2f".format(longest.toDouble() / STEPS_PER_SECOND)}s, $pocketed bodies pocketed, $boards boards finished",
        )
    }
}
