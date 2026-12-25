package app.carrom.p2p.look

import carrom.core.sim.BASELINE_HALF_LENGTH
import carrom.core.sim.BASELINE_Y
import carrom.core.sim.COIN_RADIUS
import carrom.core.sim.HALF_BOARD
import carrom.core.sim.POCKET_CENTRE
import carrom.core.sim.POCKET_RADIUS
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sqrt

/**
 * What is painted has to be where the rules say it is: a man that looks as if
 * it is over a pocket must be one the simulation will drop, and one that
 * looks as if it touches a cushion must be about to bounce. This looks at the
 * finished picture, not at the painter's arithmetic.
 */
class BoardTruthTest {
    private val side = 1044
    private val plan = BoardPlan(side)
    private val picture = BoardPainter.paint(side)
    private val signs = listOf(-1.0, 1.0)

    private fun pixel(x: Double, y: Double): Int = picture.pixels[plan.at(y).toInt() * side + plan.at(x).toInt()]

    private fun red(p: Int) = ((p shr 16) and 255) / 255.0
    private fun green(p: Int) = ((p shr 8) and 255) / 255.0
    private fun blue(p: Int) = (p and 255) / 255.0
    private fun there(p: Int) = (p ushr 24) / 255.0
    private fun light(p: Int) = 0.2126 * red(p) + 0.7152 * green(p) + 0.0722 * blue(p)

    /** The darkest of the pixels round a point, for lines that are barely wider than one. */
    private fun darkest(x: Double, y: Double): Double {
        val cx = plan.at(x).toInt()
        val cy = plan.at(y).toInt()
        var least = 1.0
        for (dy in -1..1) for (dx in -1..1) least = minOf(least, light(picture.pixels[(cy + dy) * side + cx + dx]))
        return least
    }

    private fun wood(what: String, x: Double, y: Double) = assertTrue("$what should be bare wood", light(pixel(x, y)) > 0.55)

    @Test
    fun thePocketsAreWhereMenFall() {
        val s = 1 / sqrt(2.0)
        for (sx in signs) for (sy in signs) {
            val cx = sx * POCKET_CENTRE
            val cy = sy * POCKET_CENTRE
            assertTrue("the middle of a pocket is dark", light(pixel(cx, cy)) < 0.12)
            // Along the line to the middle of the board: dark just inside the rim, wood just outside it.
            val inside = POCKET_RADIUS - 0.55
            val outside = POCKET_RADIUS + 0.55
            assertTrue("inside the rim is dark", light(pixel(cx - sx * inside * s, cy - sy * inside * s)) < 0.30)
            // The two pockets nearest the lamp lie in the frame's shadow, so only the others are looked at for brightness.
            if (sx > 0 || sy > 0) wood("outside the rim", cx - sx * outside * s, cy - sy * outside * s)
        }
    }

    @Test
    fun theCushionsAreWhereMenBounce() {
        for (sign in signs) {
            // The frame begins exactly where the playing surface ends.
            for ((x, y) in listOf(sign * (HALF_BOARD + 1.2) to 3.0, 3.0 to sign * (HALF_BOARD + 1.2))) {
                val p = pixel(x, y)
                assertTrue("the frame is lacquer, not wood", light(p) < 0.30 && red(p) > green(p))
            }
            wood("well inside the cushion", sign * (HALF_BOARD - 3.0), 3.0)
            wood("well inside the cushion", 3.0, sign * (HALF_BOARD - 3.0))
        }
        // Away from the lamp there is no shadow, and the wood runs right up to the cushion.
        wood("against the far cushion", HALF_BOARD - 0.45, 3.0)
        wood("against the far cushion", 3.0, HALF_BOARD - 0.45)
        // The frame is as wide as the plan says, and rounded off at the corners.
        val edge = HALF_BOARD + BoardPlan.FRAME_CM
        assertTrue("the frame reaches its edge", there(pixel(edge - 0.4, 0.0)) > 0.95)
        assertTrue("nothing is painted past it but shadow", light(pixel(-(edge + 0.6), 0.0)) < 0.05 && there(pixel(-(edge + 0.6), 0.0)) < 0.05)
        assertTrue("the corner is rounded off", there(pixel(-(edge - 0.3), -(edge - 0.3))) < 0.3)
    }

    @Test
    fun theBaselinesAreWhereTheStrikerSits() {
        for (sign in signs) for (upright in listOf(false, true)) {
            fun at(along: Double, across: Double) = if (upright) sign * across to along else along to sign * across
            fun dark(along: Double, across: Double) = at(along, across).let { (x, y) -> darkest(x, y) }
            val between = at(5.0, BASELINE_Y).let { (x, y) -> light(pixel(x, y)) }
            // The striker's line is the strip between the two drawn lines, a man wide.
            assertTrue("the outer line", dark(5.0, BASELINE_Y + COIN_RADIUS) < between - 0.20)
            assertTrue("the inner line", dark(5.0, BASELINE_Y - COIN_RADIUS) < between - 0.12)
            assertTrue("the strip between them is bare", between > 0.55)
            // It ends in a red spot at each end of the striker's travel.
            for (end in signs) {
                val (x, y) = at(end * BASELINE_HALF_LENGTH, BASELINE_Y)
                val p = pixel(x, y)
                assertTrue("a red spot closes the line", red(p) > 0.6 && green(p) < 0.45)
            }
            // And goes no further.
            val (x, y) = at(BASELINE_HALF_LENGTH + COIN_RADIUS + 1.2, BASELINE_Y + COIN_RADIUS)
            wood("past the end of the line", x, y)
        }
    }

    @Test
    fun theQueenHasHerSpot() {
        val middle = pixel(0.0, 0.0)
        assertTrue("the middle is tinted red", red(middle) > green(middle) + 0.08)
        for (sign in signs) {
            val ring = darkest(sign * COIN_RADIUS, 0.0)
            assertTrue("a ring the size of a man marks it", ring < light(pixel(sign * (COIN_RADIUS + 1.0), 0.0)) - 0.12)
        }
        wood("between the spot and the ring", 0.0, 4.0)
    }
}
