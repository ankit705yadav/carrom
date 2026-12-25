package carrom.core.sim

import kotlin.math.abs
import kotlin.math.sqrt

/**
 * What a striker sent along a straight line meets first, and how the two
 * part. Filled in by [Preview.of] and read by the aim line.
 */
class Preview {
    var kind = NOTHING
        internal set

    /** How far the striker's centre travels before the touch. */
    var distance = 0.0
        internal set

    /** The coin struck, when [kind] is [COIN]. */
    var coin = -1
        internal set

    /** The way the struck coin leaves, as a unit vector. */
    var coinDirX = 0.0
        internal set
    var coinDirY = 0.0
        internal set

    /** The struck coin's speed as a share of the striker's speed at the touch. */
    var coinSpeed = 0.0
        internal set

    /** The way the striker leaves, as a unit vector. Zero if it is pocketed. */
    var strikerDirX = 0.0
        internal set
    var strikerDirY = 0.0
        internal set

    /** The striker's speed afterwards as a share of its speed at the touch. */
    var strikerSpeed = 0.0
        internal set

    companion object {
        const val NOTHING = 0
        const val COIN = 1
        const val CUSHION = 2
        const val POCKET = 3

        /**
         * Follow a striker from ([sx], [sy]) along the unit direction
         * ([dx], [dy]) over the settled coins given, and describe its first
         * touch in [out].
         *
         * This agrees with [World] because the striker runs straight until it
         * touches something, friction only slowing it, and [World] bounces
         * bodies at the instant their rims meet. It is only ever drawn, never
         * part of a result two devices compare.
         */
        fun of(
            coinX: DoubleArray,
            coinY: DoubleArray,
            coinPocketed: BooleanArray,
            sx: Double,
            sy: Double,
            dx: Double,
            dy: Double,
            out: Preview,
        ) {
            out.kind = NOTHING
            out.distance = 0.0
            out.coin = -1
            out.coinDirX = 0.0
            out.coinDirY = 0.0
            out.coinSpeed = 0.0
            out.strikerDirX = 0.0
            out.strikerDirY = 0.0
            out.strikerSpeed = 0.0

            // A cushion.
            val wall = HALF_BOARD - STRIKER_RADIUS
            var best = Double.MAX_VALUE
            var sideways = false
            if (dx > TINY) {
                val t = (wall - sx) / dx
                if (t < best) {
                    best = t
                    sideways = true
                }
            } else if (dx < -TINY) {
                val t = (-wall - sx) / dx
                if (t < best) {
                    best = t
                    sideways = true
                }
            }
            if (dy > TINY) {
                val t = (wall - sy) / dy
                if (t < best) {
                    best = t
                    sideways = false
                }
            } else if (dy < -TINY) {
                val t = (-wall - sy) / dy
                if (t < best) {
                    best = t
                    sideways = false
                }
            }
            if (best == Double.MAX_VALUE) return
            var kind = CUSHION

            // A pocket: the striker drops once its centre is over the hole.
            for (corner in 0 until 4) {
                val px = if (corner % 2 == 0) POCKET_CENTRE else -POCKET_CENTRE
                val py = if (corner < 2) POCKET_CENTRE else -POCKET_CENTRE
                val t = reachAlong(px - sx, py - sy, dx, dy, POCKET_RADIUS)
                if (t < best) {
                    best = t
                    kind = POCKET
                }
            }

            // A coin.
            val reach = STRIKER_RADIUS + COIN_RADIUS
            var struck = -1
            for (i in 0 until COIN_COUNT) {
                if (coinPocketed[i]) continue
                val t = reachAlong(coinX[i] - sx, coinY[i] - sy, dx, dy, reach)
                if (t < best) {
                    best = t
                    kind = COIN
                    struck = i
                }
            }

            out.kind = kind
            out.distance = if (best < 0.0) 0.0 else best
            when (kind) {
                COIN -> {
                    out.coin = struck
                    // The line between the centres as the rims meet.
                    val nx = (coinX[struck] - (sx + dx * best)) / reach
                    val ny = (coinY[struck] - (sy + dy * best)) / reach
                    val into = dx * nx + dy * ny
                    val wStriker = 1.0 / STRIKER_MASS
                    val wCoin = 1.0 / COIN_MASS
                    val impulse = (1.0 + COIN_RESTITUTION) * into / (wStriker + wCoin)
                    out.coinDirX = nx
                    out.coinDirY = ny
                    out.coinSpeed = impulse * wCoin
                    leave(out, dx - impulse * wStriker * nx, dy - impulse * wStriker * ny)
                }
                CUSHION -> {
                    if (sideways) {
                        leave(out, -dx * CUSHION_RESTITUTION, World.gripped(dy, abs(dx)))
                    } else {
                        leave(out, World.gripped(dx, abs(dy)), -dy * CUSHION_RESTITUTION)
                    }
                }
            }
        }

        private fun leave(out: Preview, vx: Double, vy: Double) {
            val speed = sqrt(vx * vx + vy * vy)
            out.strikerSpeed = speed
            if (speed > TINY) {
                out.strikerDirX = vx / speed
                out.strikerDirY = vy / speed
            }
        }

        /**
         * How far along a unit direction ([dx], [dy]) a point travels before
         * it comes within [radius] of a spot at ([cx], [cy]) from where it
         * started, or [Double.MAX_VALUE] if it never does.
         */
        private fun reachAlong(cx: Double, cy: Double, dx: Double, dy: Double, radius: Double): Double {
            val along = cx * dx + cy * dy
            if (along <= 0.0) return Double.MAX_VALUE
            val offSq = cx * cx + cy * cy - along * along
            if (offSq >= radius * radius) return Double.MAX_VALUE
            val t = along - sqrt(radius * radius - offSq)
            return if (t < 0.0) 0.0 else t
        }

        private const val TINY = 1e-9
    }
}
