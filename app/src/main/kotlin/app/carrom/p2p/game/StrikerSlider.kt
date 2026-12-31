package app.carrom.p2p.game

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.dp
import app.carrom.p2p.look.BoardPlan
import app.carrom.p2p.look.man
import app.carrom.p2p.look.rememberKit
import app.carrom.p2p.ui.Ink
import carrom.core.sim.BASELINE_HALF_LENGTH
import carrom.core.sim.STRIKER
import carrom.core.sim.STRIKER_RADIUS
import kotlin.math.abs

/**
 * Where the striker sits on its line, as something to take hold of. It is the
 * baseline lifted off the board and laid out wider: the same pair of rails
 * closed by a red dot at each end, with the striker itself as the thumb.
 * Drag the thumb, or touch the rails anywhere to bring it there. Keep the
 * finger down and pull it away from the slider to aim and shoot from here
 * too, the same way as on the board.
 *
 * Left and right are the screen's, so it reads the same when the board is
 * turned for the player holding black. With [far] it is the slider on the far
 * side of the board, for the second of two people sharing the phone. With
 * [compact] it is a little shorter, for screens with no height to spare.
 */
@Composable
fun StrikerSlider(controller: GameController, far: Boolean = false, compact: Boolean = false, modifier: Modifier = Modifier) {
    controller.revision // whose turn it is, and whether a shot is rolling
    val active = controller.canPlace(far)
    val sign = if (controller.flipped) -1.0 else 1.0
    // Out of use, the thumb waits in the middle, where the next turn starts.
    val fraction = if (active) fractionOf(controller.strikerX, sign) else 0.5f
    val thumbPx = with(LocalDensity.current) { THUMB_DP.dp.toPx() }
    val kit by rememberKit(thumbPx / (2f * STRIKER_RADIUS.toFloat()))

    Canvas(
        modifier
            .fillMaxWidth()
            .height(if (compact) COMPACT_HEIGHT_DP.dp else HEIGHT_DP.dp)
            .semantics {
                contentDescription = "Striker position"
                progressBarRangeInfo = ProgressBarRangeInfo(fraction, 0f..1f)
                if (!active) disabled()
                setProgress { wanted ->
                    if (!controller.canPlace(far)) {
                        false
                    } else {
                        controller.moveStriker(sign * (wanted.coerceIn(0f, 1f) * 2.0 - 1.0) * BASELINE_HALF_LENGTH)
                        true
                    }
                }
            }
            // The rails end near the edges of the screen, where the phone would take a finger for the swipe back.
            .then(if (active) Modifier.systemGestureExclusion() else Modifier)
            .pointerInput(controller, far) {
                val thumb = THUMB_DP.dp.toPx() / 2f
                val inset = thumb + EDGE_DP.dp.toPx()
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    if (!controller.canPlace(far)) return@awaitEachGesture
                    val turn = if (controller.flipped) -1.0 else 1.0
                    val travel = size.width - 2f * inset
                    fun boardX(px: Float): Double =
                        turn * (((px - inset) / travel).coerceIn(0f, 1f) * 2.0 - 1.0) * BASELINE_HALF_LENGTH

                    // Taking hold of the thumb itself must not make it jump to the finger.
                    val thumbAt = inset + travel * fractionOf(controller.strikerX, turn)
                    val hold = if (abs(down.position.x - thumbAt) <= thumb * 1.5f) thumbAt - down.position.x else 0f
                    down.consume()
                    controller.moveStriker(boardX(down.position.x + hold))

                    // Sideways the finger places the striker. Once it leaves the
                    // slider up or down it is pulling back for a shot instead,
                    // from the spot where it left.
                    val leave = PULL_START_DP.dp.toPx()
                    // A pull from here is as long, finger for finger, as one made on the board.
                    val perCm = if (controller.boardScale > 0f) controller.boardScale else (size.width + 2f * OUTSIDE_DP.dp.toPx()) / BoardPlan.SPAN_CM.toFloat()
                    val skid = SKID_DP.dp.toPx()
                    var trail: Trail? = null
                    var fromX = 0f
                    var released = false
                    var liftedAt = 0L
                    fun pullTo(px: Float, py: Float) = controller.pull(
                        turn * (px - fromX) / perCm,
                        -turn * (py - down.position.y) / perCm,
                    )
                    try {
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) {
                                released = !change.isConsumed
                                liftedAt = change.uptimeMillis
                                break
                            }
                            val at = change.position
                            if (trail == null && abs(at.y - down.position.y) > leave) {
                                trail = Trail()
                                fromX = at.x
                            }
                            val pulling = trail
                            if (pulling == null) {
                                controller.moveStriker(boardX(at.x + hold))
                            } else {
                                pulling.add(change.uptimeMillis, at.x, at.y)
                                pullTo(at.x, at.y)
                            }
                            change.consume()
                        }
                    } finally {
                        val pulled = trail
                        if (pulled != null) {
                            if (released) {
                                val from = pulled.settled(liftedAt, skid)
                                if (from >= 0) pullTo(pulled.x[from], pulled.y[from])
                                controller.release()
                            } else {
                                controller.cancelPull()
                            }
                        }
                    }
                }
            },
    ) {
        val thumb = THUMB_DP.dp.toPx() / 2f
        val inset = thumb + EDGE_DP.dp.toPx()
        val left = inset
        val right = size.width - inset
        val mid = size.height / 2f
        val dim = if (active) 1f else 0.45f
        controller.tick // the pull, while a shot is being made from here

        // The rail: a groove in the felt with a brass rod lying in it.
        val groove = 9.dp.toPx()
        drawLine(Ink.Shade.copy(alpha = 0.60f), Offset(left, mid), Offset(right, mid), groove, StrokeCap.Round)
        drawLine(Ink.Ivory.copy(alpha = 0.10f), Offset(left, mid + groove / 2), Offset(right, mid + groove / 2), 1.dp.toPx(), StrokeCap.Round)
        val rod = 3.dp.toPx()
        drawLine(
            Brush.verticalGradient(listOf(Ink.Ivory, Ink.Brass, Ink.MarigoldDeep), mid - rod / 2, mid + rod / 2),
            Offset(left, mid),
            Offset(right, mid),
            rod,
            StrokeCap.Round,
            alpha = dim,
        )
        // A notch at the middle of the line.
        drawLine(Ink.Brass.copy(alpha = dim), Offset(size.width / 2f, mid - groove * 0.9f), Offset(size.width / 2f, mid + groove * 0.9f), 1.5.dp.toPx(), StrokeCap.Round)

        // The red spots that close each end, as on the board.
        val dot = 7.dp.toPx()
        for (x in listOf(left, right)) {
            drawCircle(Ink.Shade.copy(alpha = 0.5f), dot * 1.15f, Offset(x + dot * 0.12f, mid + dot * 0.16f))
            drawCircle(Brush.linearGradient(listOf(Ink.Ivory, Ink.Brass, Ink.MarigoldDeep), Offset(x - dot, mid - dot), Offset(x + dot, mid + dot)), dot, Offset(x, mid), alpha = dim)
            drawCircle(Ink.Lac.copy(alpha = dim), dot * 0.58f, Offset(x, mid))
        }

        val at = Offset(left + (right - left) * fraction, mid)
        if (active && !controller.pulling) {
            // The same soft ring the striker wears on the board: this is yours to move.
            drawCircle(Ink.Marigold.copy(alpha = 0.45f), thumb * 1.30f, at, style = Stroke(2.dp.toPx()))
        }
        kit?.let { man(it, STRIKER, at, alpha = if (active) 1f else 0.40f) }
        if (active && controller.pulling) {
            // The pull shows here too: a ring that fills as the shot gets harder.
            val power = controller.pullFraction.toFloat()
            val ring = thumb * 1.34f
            drawArc(
                color = lerp(Ink.Marigold, Ink.Lac, power),
                startAngle = -90f,
                sweepAngle = 360f * power,
                useCenter = false,
                topLeft = at - Offset(ring, ring),
                size = Size(ring * 2, ring * 2),
                style = Stroke(3.dp.toPx(), cap = StrokeCap.Round),
            )
        }
    }
}

/** Where along the slider, from nought at the screen's left to one at its right, the striker at [strikerX] shows. */
private fun fractionOf(strikerX: Double, sign: Double): Float =
    (0.5 + sign * strikerX / (2.0 * BASELINE_HALF_LENGTH)).toFloat().coerceIn(0f, 1f)

private const val HEIGHT_DP = 48
private const val COMPACT_HEIGHT_DP = 40
private const val THUMB_DP = 30

/** How far up or down the finger must leave its starting height before it is pulling back, not sliding. */
private const val PULL_START_DP = 22

/** The padding the game screen puts either side of the slider, which the board above it does not have. */
private const val OUTSIDE_DP = 14

/** Room left beyond the thumb at each end of its travel. */
private const val EDGE_DP = 6
