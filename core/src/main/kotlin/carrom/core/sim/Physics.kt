package carrom.core.sim

import kotlin.math.abs
import kotlin.math.sqrt

/**
 * The moving bodies of one shot, stepped at a fixed rate until everything is
 * at rest.
 *
 * Two devices given the same starting positions and the same shot must end on
 * bit-identical positions, because only the shot crosses the network. To keep
 * that true, nothing in [step] may use anything except `+ - * /`, [sqrt] and
 * [abs] on doubles. Those are exactly specified by IEEE 754 and give the same
 * bits on every device. `sin`, `cos`, `atan2`, `pow`, `hypot` and `exp` come
 * from the platform maths library and do not. Bodies are always visited in
 * index order, and nothing depends on the clock or on frame rate.
 */
class World {
    val x = DoubleArray(BODY_COUNT)
    val y = DoubleArray(BODY_COUNT)
    val vx = DoubleArray(BODY_COUNT)
    val vy = DoubleArray(BODY_COUNT)

    /** On the board and taking part in the simulation. */
    val live = BooleanArray(BODY_COUNT)

    /** Bodies that dropped into a pocket during this shot, in the order they fell. */
    val pocketed = IntArray(BODY_COUNT)
    var pocketedCount = 0
        private set

    var steps = 0
        private set

    // Steps in a row where nothing had any speed but overlaps were still being
    // shuffled apart. A jam against a cushion can shuffle for a long time
    // without visibly moving, so it is cut short.
    private var stillSteps = 0

    /** Hears collisions as they happen, for sound. Never affects the simulation. */
    var events: Events? = null

    interface Events {
        /** Two bodies struck each other, closing at [speed] cm/s. */
        fun onBodiesHit(speed: Double, strikerInvolved: Boolean)
        fun onCushionHit(speed: Double)
        fun onPocketed(body: Int)
    }

    // A body shifted out of an overlap has to be looked at again next step even
    // if it is not moving, in case the shift pushed it into a third body.
    private var nudged = BooleanArray(BODY_COUNT)
    private var nudgedNext = BooleanArray(BODY_COUNT)

    /** Put the coins where a settled board has them, with the striker off the board. */
    fun load(coinX: DoubleArray, coinY: DoubleArray, coinPocketed: BooleanArray) {
        for (i in 0 until COIN_COUNT) {
            live[i] = !coinPocketed[i]
            x[i] = if (live[i]) coinX[i] else 0.0
            y[i] = if (live[i]) coinY[i] else 0.0
            vx[i] = 0.0
            vy[i] = 0.0
        }
        live[STRIKER] = false
        x[STRIKER] = 0.0
        y[STRIKER] = 0.0
        vx[STRIKER] = 0.0
        vy[STRIKER] = 0.0
        for (i in 0 until BODY_COUNT) {
            nudged[i] = false
            nudgedNext[i] = false
        }
        pocketedCount = 0
        steps = 0
        stillSteps = 0
    }

    /** Place the striker on [player]'s baseline and send it off. */
    fun launch(player: Int, strikerX: Double, velX: Double, velY: Double) {
        live[STRIKER] = true
        x[STRIKER] = strikerX
        y[STRIKER] = baselineY(player)
        vx[STRIKER] = velX
        vy[STRIKER] = velY
    }

    /** Advance one fixed step. Returns false once everything has come to rest. */
    fun step(): Boolean {
        if (steps >= MAX_SHOT_STEPS) {
            for (i in 0 until BODY_COUNT) {
                vx[i] = 0.0
                vy[i] = 0.0
            }
            return false
        }
        steps++

        // Friction, then movement.
        for (i in 0 until BODY_COUNT) {
            if (!live[i]) continue
            val ux = vx[i]
            val uy = vy[i]
            if (ux == 0.0 && uy == 0.0) continue
            val speed = sqrt(ux * ux + uy * uy)
            val drop = (FRICTION + DRAG * speed) * DT
            if (speed <= drop) {
                vx[i] = 0.0
                vy[i] = 0.0
            } else {
                val keep = (speed - drop) / speed
                val nx = ux * keep
                val ny = uy * keep
                vx[i] = nx
                vy[i] = ny
                x[i] += nx * DT
                y[i] += ny * DT
            }
        }

        // Body against body.
        for (i in 0 until BODY_COUNT - 1) {
            if (!live[i]) continue
            val iBusy = vx[i] != 0.0 || vy[i] != 0.0 || nudged[i] || nudgedNext[i]
            for (j in i + 1 until BODY_COUNT) {
                if (!live[j]) continue
                if (!iBusy && vx[j] == 0.0 && vy[j] == 0.0 && !nudged[j] && !nudgedNext[j]) continue
                val dx = x[j] - x[i]
                val dy = y[j] - y[i]
                val reach = radiusOf(i) + radiusOf(j)
                val distSq = dx * dx + dy * dy
                if (distSq >= reach * reach) continue

                val wi = if (i == STRIKER) 1.0 / STRIKER_MASS else 1.0 / COIN_MASS
                val wj = if (j == STRIKER) 1.0 / STRIKER_MASS else 1.0 / COIN_MASS
                val wSum = wi + wj
                nudgedNext[i] = true
                nudgedNext[j] = true

                // The pair is found already overlapping, some way into the
                // step. If they met during this step, go back to the instant
                // their rims touched and bounce them there: the line between
                // the centres at that instant is the true direction of the
                // hit. Taking it from the overlapped positions instead would
                // turn a glancing hit by up to two degrees.
                val rvx = vx[j] - vx[i]
                val rvy = vy[j] - vy[i]
                val approach = dx * rvx + dy * rvy
                if (approach < 0.0) {
                    // Solve |d - rv t| = reach for how long ago they touched.
                    val rvSq = rvx * rvx + rvy * rvy
                    val back = (approach + sqrt(approach * approach - rvSq * (distSq - reach * reach))) / rvSq
                    if (back <= DT) {
                        x[i] -= vx[i] * back
                        y[i] -= vy[i] * back
                        x[j] -= vx[j] * back
                        y[j] -= vy[j] * back
                        val cx = x[j] - x[i]
                        val cy = y[j] - y[i]
                        val touch = sqrt(cx * cx + cy * cy)
                        val nx = cx / touch
                        val ny = cy / touch
                        val closing = rvx * nx + rvy * ny
                        if (closing < 0.0) {
                            val impulse = -(1.0 + COIN_RESTITUTION) * closing / wSum
                            vx[i] -= impulse * wi * nx
                            vy[i] -= impulse * wi * ny
                            vx[j] += impulse * wj * nx
                            vy[j] += impulse * wj * ny
                            events?.onBodiesHit(-closing, j == STRIKER)
                        }
                        // The rest of the step, at the speeds they left with.
                        x[i] += vx[i] * back
                        y[i] += vy[i] * back
                        x[j] += vx[j] * back
                        y[j] += vy[j] * back
                        continue
                    }
                }

                // They were overlapping before this step began, shoved there
                // by a third body. Push the pair apart, the lighter body
                // moving further, and bounce them if they are closing.
                val dist = sqrt(distSq)
                val nx: Double
                val ny: Double
                if (dist > 0.0) {
                    nx = dx / dist
                    ny = dy / dist
                } else {
                    nx = 1.0
                    ny = 0.0
                }
                val gap = reach - dist + SEPARATION_SLOP
                val shiftI = gap * (wi / wSum)
                val shiftJ = gap * (wj / wSum)
                x[i] -= nx * shiftI
                y[i] -= ny * shiftI
                x[j] += nx * shiftJ
                y[j] += ny * shiftJ
                val closing = rvx * nx + rvy * ny
                if (closing < 0.0) {
                    val impulse = -(1.0 + COIN_RESTITUTION) * closing / wSum
                    vx[i] -= impulse * wi * nx
                    vy[i] -= impulse * wi * ny
                    vx[j] += impulse * wj * nx
                    vy[j] += impulse * wj * ny
                    events?.onBodiesHit(-closing, j == STRIKER)
                }
            }
        }

        // Pockets, then cushions.
        var moving = false
        var anySpeed = false
        for (i in 0 until BODY_COUNT) {
            if (!live[i]) continue
            val px = abs(x[i]) - POCKET_CENTRE
            val py = abs(y[i]) - POCKET_CENTRE
            if (px * px + py * py < POCKET_RADIUS * POCKET_RADIUS) {
                live[i] = false
                vx[i] = 0.0
                vy[i] = 0.0
                pocketed[pocketedCount++] = i
                events?.onPocketed(i)
                continue
            }
            val limit = HALF_BOARD - radiusOf(i)
            if (x[i] > limit) {
                x[i] = limit
                nudgedNext[i] = true
                if (vx[i] > 0.0) {
                    events?.onCushionHit(vx[i])
                    vy[i] = gripped(vy[i], vx[i])
                    vx[i] = -vx[i] * CUSHION_RESTITUTION
                }
            } else if (x[i] < -limit) {
                x[i] = -limit
                nudgedNext[i] = true
                if (vx[i] < 0.0) {
                    events?.onCushionHit(-vx[i])
                    vy[i] = gripped(vy[i], -vx[i])
                    vx[i] = -vx[i] * CUSHION_RESTITUTION
                }
            }
            if (y[i] > limit) {
                y[i] = limit
                nudgedNext[i] = true
                if (vy[i] > 0.0) {
                    events?.onCushionHit(vy[i])
                    vx[i] = gripped(vx[i], vy[i])
                    vy[i] = -vy[i] * CUSHION_RESTITUTION
                }
            } else if (y[i] < -limit) {
                y[i] = -limit
                nudgedNext[i] = true
                if (vy[i] < 0.0) {
                    events?.onCushionHit(-vy[i])
                    vx[i] = gripped(vx[i], -vy[i])
                    vy[i] = -vy[i] * CUSHION_RESTITUTION
                }
            }
            if (vx[i] != 0.0 || vy[i] != 0.0) {
                moving = true
                anySpeed = true
            } else if (nudgedNext[i]) {
                moving = true
            }
        }
        if (anySpeed) {
            stillSteps = 0
        } else if (moving && ++stillSteps > MAX_STILL_STEPS) {
            moving = false
        }

        val spent = nudged
        nudged = nudgedNext
        nudgedNext = spent
        for (i in 0 until BODY_COUNT) nudgedNext[i] = false
        return moving
    }

    /** Run the shot to rest without drawing it. */
    fun runToRest() {
        while (step()) {
            // Nothing to do between steps.
        }
    }

    companion object {
        /**
         * A body's speed [along] a cushion after it has hit that cushion at
         * speed [into]. The rim drags on the rail for the moment they touch,
         * harder the harder the hit, but never by more than [CUSHION_ROLL] of
         * the speed along it. This is what brings a coin off a cushion at
         * about the angle it arrived, instead of skidding away along the rail.
         */
        fun gripped(along: Double, into: Double): Double {
            val grip = CUSHION_FRICTION * (1.0 + CUSHION_RESTITUTION) * into
            val most = abs(along) * CUSHION_ROLL
            val lost = if (grip < most) grip else most
            return if (along > 0.0) along - lost else along + lost
        }

        /** Extra distance added when separating an overlap, so it stays separated. */
        private const val SEPARATION_SLOP = 1e-9

        /** A tenth of a second. */
        private const val MAX_STILL_STEPS = STEPS_PER_SECOND / 10
    }

    /** Drop [body] into a pocket without simulating, to set up a rules test. */
    internal fun pocketNow(body: Int) {
        live[body] = false
        vx[body] = 0.0
        vy[body] = 0.0
        pocketed[pocketedCount++] = body
    }

    fun wasPocketed(body: Int): Boolean {
        for (k in 0 until pocketedCount) if (pocketed[k] == body) return true
        return false
    }
}
