package app.carrom.p2p.game

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import kotlin.math.sqrt

/**
 * Touch on the board aims and shoots. Put a finger down anywhere, drag back
 * the way a catapult pulls, and let go: the striker leaves in the opposite
 * direction of the drag, harder the further it went.
 *
 * The pull is measured from where the finger went down, not from the striker,
 * so a tap never shoots and the finger does not have to cover the striker
 * while aiming. Moving the striker along its line is the slider's job; see
 * [StrikerSlider].
 */
fun Modifier.aimInput(controller: GameController): Modifier = pointerInput(controller) {
    val skid = SKID_DP.dp.toPx()
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        if (!controller.session.canShoot()) return@awaitEachGesture

        val layout = BoardLayout(Size(size.width.toFloat(), size.height.toFloat()), controller.flipped)
        val trail = Trail()
        trail.add(down.uptimeMillis, down.position.x, down.position.y)
        down.consume()

        var released = false
        var liftedAt = down.uptimeMillis
        try {
            while (true) {
                val event = awaitPointerEvent()
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                if (!change.pressed) {
                    // When the system takes the touch away, for the home gesture
                    // or an incoming call, it arrives looking like a lift that
                    // has already been used up. That is not the player letting go.
                    released = !change.isConsumed
                    liftedAt = change.uptimeMillis
                    break
                }
                trail.add(change.uptimeMillis, change.position.x, change.position.y)
                controller.pull(
                    layout.boardX(change.position.x) - layout.boardX(down.position.x),
                    layout.boardY(change.position.y) - layout.boardY(down.position.y),
                )
                change.consume()
            }
        } finally {
            if (released) {
                val from = trail.settled(liftedAt, skid)
                if (from >= 0) {
                    controller.pull(
                        layout.boardX(trail.x[from]) - layout.boardX(down.position.x),
                        layout.boardY(trail.y[from]) - layout.boardY(down.position.y),
                    )
                }
                controller.release()
            } else {
                controller.cancelPull()
            }
        }
    }
}

/** The last few places the finger has been, newest overwriting oldest. */
internal class Trail {
    val time = LongArray(SIZE)
    val x = FloatArray(SIZE)
    val y = FloatArray(SIZE)
    private var next = 0
    private var count = 0

    fun add(at: Long, px: Float, py: Float) {
        time[next] = at
        x[next] = px
        y[next] = py
        next = (next + 1) % SIZE
        if (count < SIZE) count++
    }

    /** Index of the newest entry, or -1 if there is none. */
    fun last(): Int = if (count == 0) -1 else (next - 1 + SIZE) % SIZE

    /** Index of the newest entry no later than [at], or -1 if every entry is later. */
    fun before(at: Long): Int {
        for (back in 1..count) {
            val i = (next - back + SIZE) % SIZE
            if (time[i] <= at) return i
        }
        return -1
    }

    /**
     * Index of the place to shoot from, for a finger that left the glass at
     * [liftedAt], or -1 if the trail is empty.
     *
     * A finger leaving the glass rolls off it, dragging the touch a few pixels
     * in its last moments. If it has moved no more than [skid] pixels since
     * [SETTLE_MILLIS] before the lift, the shot is taken from where it was
     * then, which is the pull the aim line showed. A finger that moved further
     * was still pulling, and is taken where it ended.
     */
    fun settled(liftedAt: Long, skid: Float): Int {
        val last = last()
        val held = before(liftedAt - SETTLE_MILLIS)
        if (last < 0 || held < 0) return last
        val dx = x[last] - x[held]
        val dy = y[last] - y[held]
        return if (sqrt(dx * dx + dy * dy) <= skid) held else last
    }

    private companion object {
        const val SIZE = 48
    }
}

/** How far back from the lift to look for the pull the player was holding. */
private const val SETTLE_MILLIS = 50L

/** A finger that moved less than this in that time was holding still and skidded off. */
internal const val SKID_DP = 10
