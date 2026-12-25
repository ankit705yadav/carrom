package carrom.core

import carrom.core.match.Bot
import carrom.core.match.Rng
import carrom.core.rules.Rules
import carrom.core.sim.BODY_COUNT
import carrom.core.sim.COIN_COUNT
import carrom.core.sim.COIN_RADIUS
import carrom.core.sim.DRAG
import carrom.core.sim.FRICTION
import carrom.core.sim.DT
import carrom.core.sim.HALF_BOARD
import carrom.core.sim.MAX_SHOT_SPEED
import carrom.core.sim.Preview
import carrom.core.sim.STRIKER
import carrom.core.sim.STRIKER_MASS
import carrom.core.sim.STRIKER_RADIUS
import carrom.core.sim.WHITE
import carrom.core.sim.World
import carrom.core.sim.baselineY
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * How the board behaves, as numbers a player would recognise: how far a hard
 * shot runs, how a coin comes off a cushion, and whether a struck coin goes
 * where the contact says it should.
 */
class PhysicsTest {

    /** A board with only the coins listed on it, each given as index, x, y. */
    private fun board(vararg coins: Triple<Int, Double, Double>): World {
        val x = DoubleArray(COIN_COUNT)
        val y = DoubleArray(COIN_COUNT)
        val gone = BooleanArray(COIN_COUNT) { true }
        for ((i, cx, cy) in coins) {
            x[i] = cx
            y[i] = cy
            gone[i] = false
        }
        return World().also { it.load(x, y, gone) }
    }

    private fun degrees(radians: Double) = radians * 180.0 / Math.PI

    @Test
    fun aFullPowerStrikerCrossesTheBoardAboutTwoAndAHalfTimes() {
        val w = board()
        w.launch(WHITE, 0.0, 0.0, MAX_SHOT_SPEED)
        var path = 0.0
        var last = w.y[STRIKER]
        do {
            val moving = w.step()
            path += abs(w.y[STRIKER] - last)
            last = w.y[STRIKER]
        } while (moving)
        val crossings = path / (2.0 * (HALF_BOARD - STRIKER_RADIUS))
        println("crossings at full power: ${"%.2f".format(crossings)}")
        assertTrue("a full-power striker crossed the board $crossings times", crossings in 2.2..2.7)
    }

    /** The angle, from straight out of the cushion, that a striker leaves at after arriving at [arriving]. */
    private fun bounceAngle(arriving: Double): Double {
        val w = board()
        val a = arriving * Math.PI / 180.0
        w.launch(WHITE, 21.0, cos(a) * 300.0, sin(a) * 300.0)
        while (w.vx[STRIKER] > 0.0) assertTrue(w.step())
        return degrees(atan2(abs(w.vy[STRIKER]), abs(w.vx[STRIKER])))
    }

    @Test
    fun aCushionBounceLeavesNearTheAngleItArrivedAt() {
        val report = StringBuilder("cushion bounce, in to out:")
        for (arriving in listOf(20.0, 30.0, 45.0, 60.0, 70.0)) {
            val leaving = bounceAngle(arriving)
            report.append(" ${arriving.toInt()}° to ${"%.1f".format(leaving)}°")
        }
        println(report)
        for (arriving in listOf(20.0, 30.0, 45.0, 60.0, 70.0)) {
            val leaving = bounceAngle(arriving)
            // A shallow hit grips the rail for as much as it can, and comes off a little steeper.
            val allowed = 7.0
            assertTrue("arriving at $arriving° left at $leaving°", abs(leaving - arriving) <= allowed)
        }
        assertTrue(bounceAngle(45.0) in 40.0..44.0)
    }

    /**
     * Send the striker at a lone coin and compare the way the coin leaves
     * with the line between the two centres at the instant they touch.
     * Returns the difference in degrees, signed.
     */
    private fun cutError(sx: Double, dx: Double, dy: Double, speed: Double, coinX: Double, coinY: Double): Double {
        val w = board(Triple(0, coinX, coinY))
        val sy = baselineY(WHITE)
        w.launch(WHITE, sx, dx * speed, dy * speed)

        // Where the centres are when the rims meet, by geometry alone.
        val reach = STRIKER_RADIUS + COIN_RADIUS
        val cx = coinX - sx
        val cy = coinY - sy
        val along = cx * dx + cy * dy
        val offSq = cx * cx + cy * cy - along * along
        check(offSq < reach * reach) { "this shot misses the coin" }
        val t = along - sqrt(reach * reach - offSq)
        val nx = (coinX - (sx + dx * t)) / reach
        val ny = (coinY - (sy + dy * t)) / reach

        while (w.vx[0] == 0.0 && w.vy[0] == 0.0) assertTrue("the striker never reached the coin", w.step())
        val vx = w.vx[0]
        val vy = w.vy[0]
        return degrees(atan2(nx * vy - ny * vx, nx * vx + ny * vy))
    }

    @Test
    fun aStruckCoinLeavesAlongTheLineOfCentres() {
        var worst = 0.0
        var total = 0.0
        var count = 0
        var speed = 90.0
        while (speed <= MAX_SHOT_SPEED) {
            var offset = -3.4
            while (offset <= 3.4) {
                // Straight up the board, and across it at a slant.
                val straight = abs(cutError(offset, 0.0, 1.0, speed, 0.0, 4.0))
                val slant = abs(cutError(-12.0 + offset, 0.6, 0.8, speed, 6.0, -1.0))
                worst = maxOf(worst, straight, slant)
                total += straight + slant
                count += 2
                offset += 0.17
            }
            speed += 13.0
        }
        println("struck coin against line of centres over $count shots: worst ${"%.5f".format(worst)}°, mean ${"%.5f".format(total / count)}°")
        assertTrue("a struck coin left $worst° off the line of centres", worst < 0.001)
    }

    /** Moving the striker over a hair must move the coin's path a hair, the same way every time. */
    @Test
    fun aSmallChangeInAimGivesASmallChangeInTheCoinsPath() {
        var reversals = 0
        var biggestJump = 0.0
        var previous = Double.NaN
        var previousStep = Double.NaN
        var offset = 1.0
        while (offset <= 2.0) {
            val angle = cutError(offset, 0.0, 1.0, MAX_SHOT_SPEED, 0.0, 4.0) +
                degrees(atan2(-offset, sqrt((STRIKER_RADIUS + COIN_RADIUS).let { it * it } - offset * offset)))
            if (!previous.isNaN()) {
                val step = angle - previous
                if (!previousStep.isNaN() && step * previousStep < 0.0) reversals++
                biggestJump = maxOf(biggestJump, abs(step))
                previousStep = step
            }
            previous = angle
            offset += 0.002
        }
        println("aim sweep at full power: $reversals reversals, biggest step ${"%.4f".format(biggestJump)}°")
        assertEquals("the coin's direction went back and forth as the aim moved one way", 0, reversals)
        assertTrue("the coin's direction jumped $biggestJump° for a 0.002 cm change in aim", biggestJump < 0.1)
    }

    /**
     * The aim line promises what the first touch will do. Play random shots
     * and hold the simulation to that promise: the same thing touched, the
     * struck coin leaving the same way, the striker coming off the same way.
     */
    @Test
    fun theAimLineAgreesWithTheSimulation() {
        val rng = Rng(5L)
        val w = World()
        val said = Preview()
        val nearby = Preview()
        var state = Rules.newMatch(1L)
        var coins = 0
        var cushions = 0
        var pockets = 0
        var skipped = 0
        var worst = 0.0
        val shots = 600
        for (n in 0 until shots) {
            if (state.isOver) state = Rules.nextBoard(state)
            val shot = Bot.randomShot(state, rng)
            val sy = baselineY(state.toMove)
            val speed = sqrt(shot.vx * shot.vx + shot.vy * shot.vy)
            val dx = shot.vx / speed
            val dy = shot.vy / speed
            Preview.of(state.x, state.y, state.pocketed, shot.strikerX, sy, dx, dy, said)

            // A shot that only just clips or misses something is a coin toss
            // between two outcomes; leave those out.
            var clear = true
            for (turn in listOf(-0.3, 0.3)) {
                val a = turn * Math.PI / 180.0
                Preview.of(
                    state.x, state.y, state.pocketed, shot.strikerX, sy,
                    dx * cos(a) - dy * sin(a), dx * sin(a) + dy * cos(a), nearby,
                )
                if (nearby.kind != said.kind || nearby.coin != said.coin) clear = false
            }

            w.load(state.x, state.y, state.pocketed)
            w.launch(state.toMove, shot.strikerX, shot.vx, shot.vy)
            var seen = Preview.NOTHING
            var struck = -1
            var arrivingSpeed = 0.0
            while (seen == Preview.NOTHING) {
                val bx = w.vx[STRIKER]
                val by = w.vy[STRIKER]
                val rolling = w.step()
                arrivingSpeed = sqrt(bx * bx + by * by).let { it - (FRICTION + DRAG * it) * DT }
                for (i in 0 until COIN_COUNT) {
                    if (w.vx[i] != 0.0 || w.vy[i] != 0.0) {
                        struck = i
                        seen = Preview.COIN
                    }
                }
                if (seen == Preview.NOTHING && !w.live[STRIKER]) seen = Preview.POCKET
                if (seen == Preview.NOTHING && w.vx[STRIKER] == 0.0 && w.vy[STRIKER] == 0.0) {
                    // A soft shot that ran out of speed before touching anything.
                    clear = false
                    break
                }
                if (seen == Preview.NOTHING) {
                    val turned = bx * w.vy[STRIKER] - by * w.vx[STRIKER]
                    val ahead = bx * w.vx[STRIKER] + by * w.vy[STRIKER]
                    if (ahead <= 0.0 || abs(turned) > 1e-9 * ahead) seen = Preview.CUSHION
                }
                if (!rolling) break
            }
            // A coin lying against a cushion is driven into it in the very step
            // it is struck, which is a second touch, not the first.
            if (seen == Preview.COIN) {
                val edge = HALF_BOARD - COIN_RADIUS - 0.5
                val wall = HALF_BOARD - STRIKER_RADIUS - 0.5
                if (abs(w.x[struck]) > edge || abs(w.y[struck]) > edge) clear = false
                if (abs(w.x[STRIKER]) > wall || abs(w.y[STRIKER]) > wall) clear = false
            }
            if (clear && seen != Preview.NOTHING) {
                assertEquals("shot $n touched something else first", said.kind, seen)
                when (seen) {
                    Preview.COIN -> {
                        assertEquals("shot $n struck a different coin", said.coin, struck)
                        val coinOff = between(said.coinDirX, said.coinDirY, w.vx[struck], w.vy[struck])
                        val strikerOff = between(said.strikerDirX, said.strikerDirY, w.vx[STRIKER], w.vy[STRIKER])
                        worst = maxOf(worst, coinOff, strikerOff)
                        val coinSpeed = sqrt(w.vx[struck] * w.vx[struck] + w.vy[struck] * w.vy[struck])
                        assertEquals("coin speed in shot $n", said.coinSpeed, coinSpeed / arrivingSpeed, 1e-6)
                        coins++
                    }
                    Preview.CUSHION -> {
                        worst = maxOf(worst, between(said.strikerDirX, said.strikerDirY, w.vx[STRIKER], w.vy[STRIKER]))
                        cushions++
                    }
                    else -> pockets++
                }
            } else {
                skipped++
            }
            w.runToRest()
            Rules.resolve(state, w)
        }
        println(
            "aim line against simulation over $shots shots: $coins coins, $cushions cushions, $pockets pockets, " +
                "$skipped left out as too close to call, worst direction ${"%.6f".format(worst)}°",
        )
        assertTrue("too few shots were compared", coins + cushions + pockets > shots * 2 / 3)
        assertTrue("the aim line was $worst° out", worst < 0.001)
    }

    /** The angle in degrees between two directions. */
    private fun between(ax: Double, ay: Double, bx: Double, by: Double): Double =
        abs(degrees(atan2(ax * by - ay * bx, ax * bx + ay * by)))

    @Test
    fun momentumIsKeptWhenBodiesCollide() {
        // A coin into a coin, off centre.
        val coins = board(Triple(0, -0.9, -10.0), Triple(1, 0.9, 0.0))
        coins.vy[0] = 220.0
        while (coins.vx[1] == 0.0 && coins.vy[1] == 0.0) {
            val beforeY = coins.vy[0]
            assertTrue(coins.step())
            if (coins.vy[1] != 0.0) {
                // Sliding friction took its bit from the moving coin during the step.
                assertEquals(0.0, coins.vx[0] + coins.vx[1], 1e-9)
                assertEquals(beforeY, coins.vy[0] + coins.vy[1], (FRICTION + DRAG * 300.0) * DT * 1.01)
            }
        }

        // The striker, three times the weight, into a coin.
        val w = board(Triple(0, 1.2, 0.0))
        w.launch(WHITE, 0.0, 0.0, 300.0)
        while (w.vx[0] == 0.0 && w.vy[0] == 0.0) {
            val beforeY = w.vy[STRIKER] * STRIKER_MASS
            assertTrue(w.step())
            if (w.vy[0] != 0.0) {
                assertEquals(0.0, w.vx[STRIKER] * STRIKER_MASS + w.vx[0], 1e-9)
                assertEquals(beforeY, w.vy[STRIKER] * STRIKER_MASS + w.vy[0], (FRICTION + DRAG * 300.0) * DT * STRIKER_MASS * 1.01)
            }
        }
    }

    @Test
    fun nothingEverGainsEnergy() {
        val rng = Rng(11L)
        val w = World()
        var state = Rules.newMatch(1L)
        for (n in 0 until 120) {
            if (state.isOver) state = Rules.nextBoard(state)
            val shot = Bot.randomShot(state, rng)
            w.load(state.x, state.y, state.pocketed)
            w.launch(state.toMove, shot.strikerX, shot.vx, shot.vy)
            var energy = energyOf(w)
            do {
                val moving = w.step()
                val now = energyOf(w)
                assertTrue("energy rose from $energy to $now in shot $n", now <= energy * (1.0 + 1e-12))
                energy = now
            } while (moving)
            Rules.resolve(state, w)
        }
    }

    private fun energyOf(w: World): Double {
        var e = 0.0
        for (i in 0 until BODY_COUNT) {
            if (!w.live[i]) continue
            val m = if (i == STRIKER) STRIKER_MASS else 1.0
            e += 0.5 * m * (w.vx[i] * w.vx[i] + w.vy[i] * w.vy[i])
        }
        return e
    }
}
