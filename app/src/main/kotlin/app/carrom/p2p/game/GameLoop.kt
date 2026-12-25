package app.carrom.p2p.game

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos

/**
 * Drives a match from the display's frame clock while its screen is showing.
 *
 * Each frame hands the controller the real time since the last one. The
 * controller turns that into a whole number of fixed simulation steps and
 * carries the remainder, so the simulation never sees the frame rate. At 2400
 * steps a second the remainder is under half a millisecond, which is why the
 * drawing uses positions as they are and does not interpolate between steps.
 */
@Composable
fun GameLoop(controller: GameController) {
    LaunchedEffect(controller) {
        var last = 0L
        while (true) {
            withFrameNanos { now ->
                val elapsed = if (last == 0L) 0L else now - last
                last = now
                controller.onFrame(elapsed)
            }
        }
    }
}
