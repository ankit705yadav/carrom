package app.carrom.p2p.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/** Lines enough to show how it goes. All of them would hide the table. */
internal const val LINES_TAUGHT = 4

/** On a phone on its side there is hardly room for the words above them. */
internal const val LINES_TAUGHT_LOW = 2

/** The hand that shows a new player how to hold and slide. */
@Stable
internal class Hand {
    /** Its fingertip, on the screen. */
    var at by mutableStateOf(Offset.Zero)

    /** 0 while it is not there. */
    var seen by mutableFloatStateOf(0f)

    /** 1 while it presses. */
    var down by mutableFloatStateOf(0f)
}

/** Everything but the bar in the dark, and out of reach, for as long as something is taught. */
@Composable
internal fun BoxScope.Dimmed() = Box(
    Modifier.matchParentSize().wrapContentSize(unbounded = true).requiredSize(4_000.dp).background(Ink.Shade.copy(alpha = 0.74f)).pointerInput(Unit) {
        awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } }
    },
)

/**
 * What to do, over the real thing opening and closing as [menu] says. Whoever
 * does it has learned it; [onDone] is for whoever would rather not.
 */
@Composable
internal fun BoxScope.Teach(step: Int, menu: HoldMenu, reactions: List<String>, lines: List<String>, onDone: () -> Unit) {
    val each = lineHeight()
    Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Column(
            Modifier.widthIn(max = 420.dp).fillMaxWidth().lacquer(18.dp, lifted = true).padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }) {
                Text(if (step == 0) "Send a reaction" else "Say it without typing", style = Type.Name, color = Ink.Marigold)
                Text(
                    if (step == 0) "Hold React, slide to the one you want, and let go. Try it." else "Hold Chat, slide to a line, and let go. Try it, or tap Chat to write your own.",
                    style = Type.Body, color = Ink.Ivory,
                )
            }
            LinkButton("Got it", onDone)
        }
        Spacer(Modifier.height(12.dp))
        // Its room is kept while it is closed, or the words would jump up and down.
        Box(Modifier.fillMaxWidth().height(if (step == 0) 66.dp else each * lines.size + 16.dp)) {
            if (menu.held) {
                if (step == 0) Faces(menu, reactions, {}, Modifier.align(Alignment.BottomStart)) else Lines(menu, lines, Modifier.align(Alignment.BottomCenter))
            }
        }
    }
}

/** The [hand] at work, over and over: it presses [from], slides to choice [to] of [menu] and lets go. */
@Composable
internal fun BoxScope.HandView(hand: Hand, menu: HoldMenu, from: () -> Rect, to: Int) {
    var origin by remember { mutableStateOf(Offset.Zero) }
    val start by rememberUpdatedState(from)
    val scale = LocalDensity.current.density
    LaunchedEffect(hand, menu, to) {
        try {
            while (true) {
                delay(450)
                val rest = start().center
                val away = rest + Offset(18 * scale, 46 * scale)
                animate(0f, 1f, animationSpec = tween(420, easing = FastOutSlowInEasing)) { v, _ ->
                    hand.at = lerp(away, rest, v)
                    hand.seen = v
                }
                animate(0f, 1f, animationSpec = tween(160)) { v, _ -> hand.down = v }
                menu.places.clear()
                menu.held = true
                delay(700)
                // On a line it points at the end, where it does not hide the words.
                val goal = menu.places[to]?.let { if (it.width > it.height * 1.5f) Offset(it.right - 16 * scale, it.center.y) else it.center }
                if (goal != null) {
                    animate(0f, 1f, animationSpec = tween(1_000, easing = FastOutSlowInEasing)) { v, _ ->
                        hand.at = lerp(rest, goal, v)
                        menu.over = menu.at(hand.at, 14 * scale)
                    }
                }
                delay(750)
                animate(1f, 0f, animationSpec = tween(160)) { v, _ -> hand.down = v }
                delay(250)
                menu.held = false
                menu.over = -1
                animate(1f, 0f, animationSpec = tween(260)) { v, _ -> hand.seen = v }
                delay(500)
            }
        } finally {
            menu.held = false
            menu.over = -1
        }
    }
    Box(
        Modifier.matchParentSize().onGloballyPositioned { origin = it.positionInRoot() }.drawBehind {
            if (hand.seen > 0f) translate(hand.at.x - origin.x, hand.at.y - origin.y) { pointing(hand.seen, hand.down) }
        },
    )
}

/** A hand with its fingertip at the origin, and a ring round that while it is [down]. */
private fun DrawScope.pointing(seen: Float, down: Float) {
    val u = 1.dp.toPx()
    if (down > 0f) {
        drawCircle(Ink.Ivory.copy(alpha = 0.30f * seen * down), 24 * u, Offset.Zero)
        drawCircle(Ink.Ivory.copy(alpha = 0.9f * seen * down), 24 * u, Offset.Zero, style = Stroke(2 * u))
    }
    // Raised a little off the glass until it presses.
    val lift = (1 - down) * 7 * u
    translate(lift * 0.5f, lift) {
        for (edge in listOf(true, false)) {
            val grow = if (edge) 1.8f * u else 0f
            val ink = (if (edge) Ink.PlumDeep else Ink.Ivory).copy(alpha = seen)
            fun part(x: Float, y: Float, w: Float, h: Float, r: Float) =
                drawRoundRect(ink, Offset(x * u - grow, y * u - grow), Size(w * u + 2 * grow, h * u + 2 * grow), CornerRadius(r * u + grow))
            part(-5.5f, -4f, 11f, 40f, 5.5f)
            part(6.5f, 17f, 9.5f, 22f, 4.75f)
            part(17f, 19f, 9f, 20f, 4.5f)
            part(27f, 22f, 8f, 18f, 4f)
            drawLine(ink, Offset(0f, 45 * u), Offset(-13 * u, 29 * u), 10 * u + 2 * grow, StrokeCap.Round)
            part(-5.5f, 28f, 40.5f, 28f, 10f)
        }
    }
}
