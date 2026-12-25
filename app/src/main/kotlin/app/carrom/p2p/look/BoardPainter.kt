package app.carrom.p2p.look

import carrom.core.sim.BASELINE_HALF_LENGTH
import carrom.core.sim.BASELINE_Y
import carrom.core.sim.COIN_RADIUS
import carrom.core.sim.HALF_BOARD
import carrom.core.sim.POCKET_CENTRE
import carrom.core.sim.POCKET_RADIUS
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Where the board lies in its picture. The picture is square and [side]
 * pixels across: the playing surface in the middle, the frame round it, and a
 * margin of bare table for the board's shadow to fall on.
 */
class BoardPlan(val side: Int) {
    /** Pixels to a centimetre. */
    val unit: Float = side / SPAN_CM.toFloat()
    val centre: Float = side / 2f

    fun px(cm: Double): Float = (cm * unit).toFloat()

    /** Board centimetres, measured from the middle, to pixels. The board is the same seen from either baseline. */
    fun at(cm: Double): Float = centre + (cm * unit).toFloat()

    companion object {
        /** Width of the lacquer frame round the playing surface, in centimetres. */
        const val FRAME_CM = 4.2

        /** Bare table round the frame. */
        const val MARGIN_CM = 1.3

        /** The whole picture, edge to edge. */
        const val SPAN_CM = 2.0 * (HALF_BOARD + FRAME_CM + MARGIN_CM)

        /** How far the frame stands above the playing surface. */
        const val RISE_CM = 0.9

        // The markings, in centimetres from the middle.
        const val RING_CM = 8.5
        const val RING_INNER_CM = 7.6
        const val LANE_FROM_CM = 12.0
        const val LANE_TO_CM = 28.6
        const val LANE_EYE_CM = 2.3
        const val BOLD_CM = 0.26
        const val THIN_CM = 0.14
    }
}

/**
 * Paints the board: birch ply in a plum lacquer frame with a brass line let
 * into it, pockets cut through at the corners, and the markings in plum ink.
 * Every measurement that matters to play comes from the rules' own constants,
 * so what is drawn is where the simulation says it is.
 */
object BoardPainter {
    private val plum = Tint(Dye.PLUM).mix(Tint(Dye.PLUM_LIFT), 0.20f)
    private val brass = Tint(Dye.BRASS)
    private val birch = Tint(Dye.BIRCH)
    private val heart = Tint(Dye.BIRCH_SHADE)
    private val ink = Tint(Dye.LINE)
    private val lac = Tint(Dye.LAC)
    private val pit = Tint(Dye.SHADE)

    fun paint(side: Int): Picture {
        val plan = BoardPlan(side)
        val u = plan.unit
        val c = plan.centre
        val half = plan.px(HALF_BOARD)
        val outer = plan.px(HALF_BOARD + BoardPlan.FRAME_CM)
        val rise = plan.px(BoardPlan.RISE_CM)
        val s = Surface(side, side)
        s.table(-0.2f * u)

        // The frame: four rails mitred at the corners, rounded over outside and in.
        s.paint(c - outer - 1, c - outer - 1, c + outer + 1, c + outer + 1) { x, y ->
            val dx = abs(x - c)
            val dy = abs(y - c)
            val d = box(x - c, y - c, outer, outer, 3.4f * u)
            cover = 0.5f - d
            val upright = dx > dy
            val along = (if (upright) y else x) / u
            val across = (if (upright) x else y) / u
            var tone = 1f + 0.11f * drift(along * 0.08f, across * 1.6f, 11) + 0.05f * drift(along * 0.45f, across * 7f, 12)
            // Where two rails meet.
            if (max(dx, dy) > half) tone *= 1f - 0.20f * (1f - abs(dx - dy) / 1.3f).coerceIn(0f, 1f)
            colour(plum, tone)
            shine = 0.85f
            val outside = 0.30f + 0.70f * quarter(-d / (0.75f * u))
            val inside = quarter((max(dx, dy) - half) / (0.42f * u))
            // Lacquer never lies quite flat, which is what makes it look wet.
            height = rise * min(outside, inside) + 0.035f * u * drift(x / u * 0.21f, y / u * 0.21f, 13)
        }

        // The brass line let into the frame.
        val line = plan.px(HALF_BOARD + BoardPlan.FRAME_CM * 0.54)
        s.paint(c - outer, c - outer, c + outer, c + outer) { x, y ->
            val d = abs(box(x - c, y - c, line, line, 2.0f * u)) - 0.085f * u
            cover = 0.5f - d
            colour(brass, 1f + 0.10f * drift(x / u * 1.4f, y / u * 1.4f, 14))
            shine = 1.3f
            dig = -0.25f
        }

        // The playing surface.
        s.paint(c - half, c - half, c + half, c + half) { x, y ->
            cover = min(0.5f - (abs(x - c) - half), 0.5f - (abs(y - c) - half))
            wood(this, x / u, y / u)
            height = 0f
            shine = 0.10f
        }

        // Pockets, cut through the ply: the cut edge shows its layers, and below is dark.
        val hole = plan.px(POCKET_RADIUS)
        for (sx in SIGNS) for (sy in SIGNS) {
            val px = plan.at(sx * POCKET_CENTRE)
            val py = plan.at(sy * POCKET_CENTRE)
            s.paint(px - hole - 2, py - hole - 2, px + hole + 2, py + hole + 2) { x, y ->
                val ox = x - px
                val oy = y - py
                val d = sqrt(ox * ox + oy * oy) - hole
                cover = 0.5f - d
                val down = ease(-d / (0.36f * u))
                val ply = 0.62f + 0.10f * sin(down * 15f)
                r = heart.r * ply + (pit.r - heart.r * ply) * down
                g = heart.g * ply + (pit.g - heart.g * ply) * down
                b = heart.b * ply + (pit.b - heart.b * ply) * down
                height = -1.25f * u * down
                shine = 0f
            }
        }

        marks(s, plan)
        return Picture(side, side, s.lit())
    }

    /**
     * A square cut from the middle of the board, [size] pixels across and
     * [unit] pixels to the centimetre, with the ring and its ticks at
     * [ring] centimetres: what the app's icon is made on.
     */
    fun middle(size: Int, unit: Float, ring: Float): Picture {
        val s = Surface(size, size)
        val c = size / 2f
        s.paint(0f, 0f, size.toFloat(), size.toFloat()) { x, y ->
            cover = 1f
            wood(this, x / unit + 40f, y / unit + 12f)
            height = 0f
            shine = 0.10f
        }
        fun mark(width: Float, distance: (Float, Float) -> Float) = s.paint(0f, 0f, size.toFloat(), size.toFloat()) { x, y ->
            cover = 0.5f - (distance(x, y) - width / 2)
            printed(this, x, y, unit, ink)
        }
        val radius = ring * unit
        mark(0.30f * unit) { x, y -> abs(sqrt((x - c) * (x - c) + (y - c) * (y - c)) - radius) }
        mark(0.16f * unit) { x, y -> abs(sqrt((x - c) * (x - c) + (y - c) * (y - c)) - radius * 0.90f) }
        for (k in 0 until 16) {
            val (ux, uy) = DIRECTIONS[k]
            val from = radius * if (k % 2 == 0) 0.66f else 0.78f
            val to = radius * 0.90f
            mark(unit * if (k % 4 == 0) 0.30f else 0.16f) { x, y -> toLine(x, y, c + ux * from, c + uy * from, c + ux * to, c + uy * to) }
        }
        return Picture(size, size, s.lit(fall = 0.08f))
    }

    /** Birch veneer: broad wavering bands, and fine streaks running the length of the sheet. */
    private fun wood(dab: Dab, gx: Float, gy: Float) {
        val warp = drift(gx * 0.030f, gy * 0.10f, 1) * 2.6f + drift(gx * 0.10f, gy * 0.45f, 2) * 0.6f
        val band = sin((gy * 0.50f + warp) * 5.2f)
        val fine = drift(gx * 0.55f, gy * 8.5f, 3)
        val pool = drift(gx * 0.045f, gy * 0.045f, 4)
        val dark = (0.5f - 0.5f * band).let { it * it } * 0.55f + 0.22f * (0.5f + 0.5f * fine) + 0.20f * (0.5f + 0.5f * pool)
        val t = (dark * 0.62f).coerceIn(0f, 1f)
        dab.r = birch.r + (heart.r - birch.r) * t
        dab.g = birch.g + (heart.g - birch.g) * t
        dab.b = birch.b + (heart.b - birch.b) * t
    }

    private fun marks(s: Surface, plan: BoardPlan) {
        val u = plan.unit
        val c = plan.centre
        val bold = plan.px(BoardPlan.BOLD_CM)
        val thin = plan.px(BoardPlan.THIN_CM)
        val coin = plan.px(COIN_RADIUS)

        fun stroke(ax: Float, ay: Float, bx: Float, by: Float, width: Float) {
            val pad = width / 2 + 1.5f
            s.paint(min(ax, bx) - pad, min(ay, by) - pad, max(ax, bx) + pad, max(ay, by) + pad) { x, y ->
                cover = 0.5f - (toLine(x, y, ax, ay, bx, by) - width / 2)
                printed(this, x, y, u, ink)
            }
        }

        fun ring(cx: Float, cy: Float, radius: Float, width: Float, colour: Tint = ink) {
            val pad = radius + width / 2 + 1.5f
            s.paint(cx - pad, cy - pad, cx + pad, cy + pad) { x, y ->
                val ox = x - cx
                val oy = y - cy
                cover = 0.5f - (abs(sqrt(ox * ox + oy * oy) - radius) - width / 2)
                printed(this, x, y, u, colour)
            }
        }

        fun disc(cx: Float, cy: Float, radius: Float, colour: Tint?, strength: Float = 1f) {
            s.paint(cx - radius - 1.5f, cy - radius - 1.5f, cx + radius + 1.5f, cy + radius + 1.5f) { x, y ->
                val ox = x - cx
                val oy = y - cy
                cover = 0.5f - (sqrt(ox * ox + oy * oy) - radius)
                if (colour == null) wood(this, x / u, y / u) else {
                    printed(this, x, y, u, colour)
                    take *= strength
                }
            }
        }

        // The middle: a ring with compass ticks, and the queen's spot.
        ring(c, c, plan.px(BoardPlan.RING_CM), bold)
        ring(c, c, plan.px(BoardPlan.RING_INNER_CM), thin)
        for (k in 0 until 16) {
            val (ux, uy) = DIRECTIONS[k]
            val from = plan.px(if (k % 2 == 0) 5.4 else 6.5)
            val to = plan.px(BoardPlan.RING_INNER_CM)
            stroke(c + ux * from, c + uy * from, c + ux * to, c + uy * to, if (k % 4 == 0) bold else thin)
        }
        disc(c, c, coin, lac, 0.22f)
        ring(c, c, coin, bold, lac)

        // Baselines: two lines a side, closed by a red spot at each end.
        val far = plan.px(BASELINE_Y + COIN_RADIUS)
        val near = plan.px(BASELINE_Y - COIN_RADIUS)
        val mid = plan.px(BASELINE_Y)
        val end = plan.px(BASELINE_HALF_LENGTH)
        for (side in 0 until 4) {
            fun x(along: Float, across: Float) = c + when (side) { 0, 1 -> along; 2 -> -across; else -> across }
            fun y(along: Float, across: Float) = c + when (side) { 0 -> across; 1 -> -across; else -> along }
            stroke(x(-end, far), y(-end, far), x(end, far), y(end, far), bold)
            stroke(x(-end, near), y(-end, near), x(end, near), y(end, near), thin)
            for (e in listOf(-end, end)) {
                disc(x(e, mid), y(e, mid), coin, null)
                disc(x(e, mid), y(e, mid), coin * 0.62f, lac)
                ring(x(e, mid), y(e, mid), coin, bold)
            }
        }

        // Lanes pointing at the pockets, each from a small eye.
        val a = plan.px(BoardPlan.LANE_FROM_CM)
        val b = plan.px(BoardPlan.LANE_TO_CM)
        val barb = 1.5f * u
        val lane = 0.2f * u
        for (sx in SIGNS) for (sy in SIGNS) {
            stroke(c + sx * a, c + sy * a, c + sx * b, c + sy * b, lane)
            stroke(c + sx * b, c + sy * b, c + sx * (b - barb * 1.4f), c + sy * (b - barb * 0.2f), lane)
            stroke(c + sx * b, c + sy * b, c + sx * (b - barb * 0.2f), c + sy * (b - barb * 1.4f), lane)
            ring(c + sx * a, c + sy * a, plan.px(BoardPlan.LANE_EYE_CM), thin)
            disc(c + sx * a, c + sy * a, 0.5f * u, ink)
        }
    }

    /** Ink on wood: it sinks in, takes unevenly, and leaves the grain to show through. */
    private fun printed(dab: Dab, x: Float, y: Float, u: Float, colour: Tint) {
        dab.take = (0.90f + 0.10f * drift(x / u * 1.1f, y / u * 1.1f, 7) - 0.14f * max(0f, drift(x / u * 5f, y / u * 5f, 8) - 0.4f)).coerceIn(0f, 0.96f)
        dab.colour(colour)
        dab.dig = -0.22f
    }

    private val SIGNS = listOf(-1f, 1f)

    /** Sixteen evenly spaced directions. */
    private val DIRECTIONS: List<Pair<Float, Float>> = run {
        val c = 0.9238795f // cos 22.5 degrees
        val s = 0.3826834f
        val d = 0.7071068f
        listOf(
            1f to 0f, c to s, d to d, s to c, 0f to 1f, -s to c, -d to d, -c to s,
            -1f to 0f, -c to -s, -d to -d, -s to -c, 0f to -1f, s to -c, d to -d, c to -s,
        )
    }
}
