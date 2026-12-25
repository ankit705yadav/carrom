package app.carrom.p2p.game

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.dp
import app.carrom.p2p.ui.Ink
import carrom.core.sim.BASELINE_HALF_LENGTH
import kotlin.math.abs

/**
 * Where the striker sits on its line, as something to take hold of. It is the
 * baseline lifted off the board and laid out wider: the same pair of rails
 * closed by a red dot at each end, with the striker itself as the thumb.
 * Drag the thumb, or touch the rails anywhere to bring it there.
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
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) break
                        controller.moveStriker(boardX(change.position.x + hold))
                        change.consume()
                    }
                }
            },
    ) {
        val thumb = THUMB_DP.dp.toPx() / 2f
        val inset = thumb + EDGE_DP.dp.toPx()
        val left = inset
        val right = size.width - inset
        val mid = size.height / 2f
        val dim = if (active) 1f else 0.4f

        // The rails, heavier on the outside as on the board.
        val gapY = 5.dp.toPx()
        val rail = Ink.Quiet.copy(alpha = 0.75f * dim)
        drawLine(rail, Offset(left, mid + gapY), Offset(right, mid + gapY), 2.dp.toPx(), StrokeCap.Round)
        drawLine(rail, Offset(left, mid - gapY), Offset(right, mid - gapY), 1.dp.toPx(), StrokeCap.Round)
        // A notch at the middle of the line.
        drawLine(rail, Offset(size.width / 2f, mid - gapY), Offset(size.width / 2f, mid + gapY), 1.dp.toPx())

        // The dots that close each end.
        val dot = 8.dp.toPx()
        for (x in listOf(left, right)) {
            drawCircle(Ink.Cloth, dot, Offset(x, mid))
            drawCircle(Ink.Lac.copy(alpha = dim), dot * 0.6f, Offset(x, mid))
            drawCircle(rail, dot, Offset(x, mid), style = Stroke(2.dp.toPx()))
        }

        val at = Offset(left + (right - left) * fraction, mid)
        if (active) {
            // The same soft ring the striker wears on the board: this is yours to move.
            drawCircle(Ink.Marigold.copy(alpha = 0.35f), thumb * 1.28f, at, style = Stroke(2.dp.toPx()))
        }
        drawStriker(at, thumb, alpha = if (active) 1f else 0.35f)
    }
}

/** Where along the slider, from nought at the screen's left to one at its right, the striker at [strikerX] shows. */
private fun fractionOf(strikerX: Double, sign: Double): Float =
    (0.5 + sign * strikerX / (2.0 * BASELINE_HALF_LENGTH)).toFloat().coerceIn(0f, 1f)

private const val HEIGHT_DP = 48
private const val COMPACT_HEIGHT_DP = 40
private const val THUMB_DP = 30

/** Room left beyond the thumb at each end of its travel. */
private const val EDGE_DP = 6
