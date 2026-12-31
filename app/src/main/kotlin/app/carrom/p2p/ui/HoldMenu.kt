package app.carrom.p2p.ui

import android.view.HapticFeedbackConstants
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalView

/**
 * Choices that open while a button is held. The finger slides to one and lets
 * go on it, all in one movement; letting go anywhere else sends nothing.
 *
 * The button has [holds], each choice has [choice], and both say where they
 * are, so the choices can be laid out in any way and anywhere.
 */
@Stable
class HoldMenu(
    /** Whether the player wants to feel the choices go by. */
    internal val felt: () -> Boolean,
) {
    /** The choices are showing because the button is being held. */
    var held by mutableStateOf(false)
        internal set

    /** The choice under the finger, or -1. */
    var over by mutableStateOf(-1)
        internal set

    internal val places = mutableStateMapOf<Int, Rect>()

    /** The nearest choice, if the finger is on one or as good as. A fingertip covers what it points at, so [near] pixels too low is still a hit. */
    internal fun at(finger: Offset, near: Float): Int =
        places.entries.filter { (_, r) -> r.inflate(near).contains(finger) }
            .minByOrNull { (_, r) -> (r.center - finger).getDistanceSquared() }?.key ?: -1
}

@Composable
fun rememberHoldMenu(felt: () -> Boolean): HoldMenu = remember { HoldMenu(felt) }

/** One of the choices of [menu]. */
fun Modifier.choice(menu: HoldMenu, n: Int): Modifier = onGloballyPositioned { menu.places[n] = it.boundsInRoot() }

/**
 * Hold to open [menu] and let go to choose, or tap for [onTap]. The gesture
 * belongs to the button it began on, wherever the finger goes, and is never
 * the phone's own swipe back from the edge of the screen.
 */
fun Modifier.holds(menu: HoldMenu, enabled: Boolean, onTap: () -> Unit, onChoose: (Int) -> Unit): Modifier = composed {
    val view = LocalView.current
    val tap by rememberUpdatedState(onTap)
    val choose by rememberUpdatedState(onChoose)
    val on by rememberUpdatedState(enabled)
    val where = remember { arrayOfNulls<LayoutCoordinates>(1) }
    systemGestureExclusion().onGloballyPositioned { where[0] = it }.pointerInput(menu) {
        awaitEachGesture {
            val down = awaitFirstDown()
            down.consume()
            val near = 14 * density
            fun root(p: Offset) = where[0]?.takeIf { it.isAttached }?.localToRoot(p) ?: p
            // Held long enough, or already on its way to somewhere: either opens the choices.
            val early = withTimeoutOrNull(HOLD_MS) {
                while (true) {
                    val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: return@withTimeoutOrNull Ended.LOST
                    if (c.changedToUp()) {
                        c.consume()
                        return@withTimeoutOrNull Ended.UP
                    }
                    if ((c.position - down.position).getDistance() > viewConfiguration.touchSlop * 1.5f) break
                }
                Ended.MOVED
            }
            if (early == Ended.UP) {
                tap()
                return@awaitEachGesture
            }
            if (early == Ended.LOST || !on) return@awaitEachGesture
            menu.places.clear()
            menu.over = -1
            menu.held = true
            if (menu.felt()) view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            try {
                while (true) {
                    val c = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                    val now = menu.at(root(c.position), near)
                    if (now != menu.over) {
                        menu.over = now
                        if (now >= 0 && menu.felt()) view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    }
                    val up = c.changedToUp()
                    c.consume()
                    if (up) {
                        if (now >= 0 && on) choose(now)
                        break
                    }
                }
            } finally {
                menu.held = false
                menu.over = -1
            }
        }
    }
}

private enum class Ended { UP, MOVED, LOST }

/** Shorter than Android's own long press, because nothing else is waiting to happen here. */
private const val HOLD_MS = 220L
