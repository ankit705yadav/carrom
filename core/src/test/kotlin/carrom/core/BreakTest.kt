package carrom.core

import carrom.core.rules.Rules
import carrom.core.sim.COIN_COUNT
import carrom.core.sim.COIN_RADIUS
import carrom.core.sim.HALF_BOARD
import carrom.core.sim.MAX_SHOT_SPEED
import carrom.core.sim.STEPS_PER_SECOND
import carrom.core.sim.WHITE
import carrom.core.sim.World
import org.junit.Assert.assertTrue
import org.junit.Test

class BreakTest {

    /** A full-power break through the middle should open the rack up. */
    @Test
    fun aHardBreakScattersTheRack() {
        val state = Rules.newMatch(1L)
        val world = World()
        world.load(state.x, state.y, state.pocketed)
        world.launch(WHITE, 0.0, 0.0, MAX_SHOT_SPEED)
        val edge = HALF_BOARD - COIN_RADIUS
        val reachedCushion = BooleanArray(COIN_COUNT)
        do {
            val rolling = world.step()
            for (i in 0 until COIN_COUNT) {
                if (world.live[i] && (Math.abs(world.x[i]) >= edge || Math.abs(world.y[i]) >= edge)) reachedCushion[i] = true
            }
        } while (rolling)
        val atCushion = reachedCushion.count { it } + world.pocketedCount

        var moved = 0
        var spread = 0.0
        for (i in 0 until COIN_COUNT) {
            if (!world.live[i]) {
                moved++
                continue
            }
            val dx = world.x[i] - state.x[i]
            val dy = world.y[i] - state.y[i]
            if (dx * dx + dy * dy > 1.0) moved++
            val r = Math.sqrt(world.x[i] * world.x[i] + world.y[i] * world.y[i])
            if (r > spread) spread = r
        }
        println("break: ${"%.2f".format(world.steps.toDouble() / STEPS_PER_SECOND)}s, $moved of $COIN_COUNT coins moved, $atCushion reached a cushion or pocket, furthest ${"%.1f".format(spread)} cm from centre, ${world.pocketedCount} pocketed")
        assertTrue("only $moved coins moved", moved == COIN_COUNT)
        assertTrue("only $atCushion coins reached a cushion", atCushion >= 2)
        assertTrue("coins only reached $spread cm", spread > 15.0)
    }
}
