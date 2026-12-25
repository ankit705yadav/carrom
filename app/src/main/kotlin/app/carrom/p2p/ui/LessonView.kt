package app.carrom.p2p.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.unit.dp
import app.carrom.p2p.data.Mode
import app.carrom.p2p.data.SavedMatch
import app.carrom.p2p.game.BoardView
import app.carrom.p2p.game.GameController
import app.carrom.p2p.game.Lesson
import app.carrom.p2p.look.ease
import kotlinx.coroutines.delay

/**
 * A lesson on a table of its own: the real board, the real tray, and a real
 * match with nobody at it but a script that slides the striker, draws it back
 * and lets go. Plays once when it comes into view, and again when tapped.
 * After that it lies still, and nothing is drawn. It makes no sound.
 */
@Composable
fun LessonView(lesson: Lesson, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var times by remember { mutableIntStateOf(0) }
    var seen by remember { mutableStateOf(false) }
    val controller = remember(lesson, times) {
        GameController(
            context, Mode.LOCAL, store = null, secretKey = ByteArray(0),
            resumed = SavedMatch(Mode.LOCAL, lesson.before(), invite = null, peer = null), invite = null,
        )
    }
    DisposableEffect(controller) { onDispose { controller.close() } }
    val stage = remember { Stage() }

    LaunchedEffect(controller, seen) {
        if (!seen) return@LaunchedEffect
        // With animations off the finger is simply there, and the shot still rolls as it does in a game.
        val moving = controller.scene.moving
        for (pull in lesson.pulls) {
            delay(650)
            val from = controller.strikerX
            if (moving) glide(360) { controller.moveStriker(from + (pull.strikerX - from) * it) }
            controller.moveStriker(pull.strikerX)
            delay(250)
            if (moving) glide(700) { controller.pull(pull.x * it, pull.y * it) }
            controller.pull(pull.x, pull.y)
            delay(450)
            controller.release()
            var last = 0L
            do withFrameNanos { now ->
                controller.onFrame(if (last == 0L) 0L else now - last)
                last = now
            } while (controller.busy)
        }
    }

    Box(
        modifier
            .widthIn(max = 380.dp)
            .fillMaxWidth()
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { times++ }
            .clearAndSetSemantics {
                contentDescription = "A board that shows it. ${lesson.says}"
                role = Role.Button
                onClick("Show it again") {
                    times++
                    true
                }
            },
    ) {
        Column {
            BoardView(
                controller,
                Modifier.onGloballyPositioned {
                    stage.board = it.boundsInRoot()
                    if (!seen && it.boundsInWindow().height > it.size.height * 0.8f) seen = true
                },
                aim = false,
            )
            Box(Modifier.padding(top = 2.dp)) { Tray(controller, stage, controller.bottomSeat, "You", compact = true) }
        }
        Carried(controller, stage, Modifier.matchParentSize())
    }
}

/** Calls [to] every frame for [millis], with how far along it is from nought to one, easing in and out. */
private suspend fun glide(millis: Int, to: (Double) -> Unit) {
    var start = 0L
    var t = 0f
    while (t < 1f) withFrameNanos { now ->
        if (start == 0L) start = now
        t = ((now - start) / (millis * 1_000_000f)).coerceAtMost(1f)
        to(ease(t).toDouble())
    }
}
