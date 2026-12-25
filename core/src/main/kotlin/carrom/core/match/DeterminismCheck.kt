package carrom.core.match

import carrom.core.rules.Rules
import carrom.core.sim.World

/**
 * A fixed sequence of shots whose result must come out the same on every
 * device. The same code runs as a unit test on the build machine and as an
 * instrumented test on phones and emulators; each compares against [GOLDEN].
 */
object DeterminismCheck {
    const val SHOTS = 500
    const val SEED = 20261224L

    /**
     * The value [run] returns for [SHOTS] shots from [SEED]. If the simulation
     * or the rules change on purpose, run the unit test and copy the new value
     * here from its failure message.
     */
    const val GOLDEN = -1027675718464036686L

    /**
     * Play [shots] random shots, starting a new board whenever one ends, and
     * fold the board hash after every shot into one number.
     */
    fun run(shots: Int = SHOTS, seed: Long = SEED, onShot: ((index: Int, hash: Long) -> Unit)? = null): Long {
        val rng = Rng(seed)
        val world = World()
        var state = Rules.newMatch(matchId = 1L)
        var folded = 0L
        for (n in 0 until shots) {
            if (state.isOver) state = Rules.nextBoard(state)
            val shot = Bot.randomShot(state, rng)
            check(Rules.isLegalShot(state, state.toMove, shot.strikerX, shot.vx, shot.vy)) { "shot $n is illegal" }
            world.load(state.x, state.y, state.pocketed)
            world.launch(state.toMove, shot.strikerX, shot.vx, shot.vy)
            world.runToRest()
            Rules.resolve(state, world)
            val h = state.hash()
            folded = folded * 1099511628211L + h
            onShot?.invoke(n, h)
        }
        return folded
    }
}
