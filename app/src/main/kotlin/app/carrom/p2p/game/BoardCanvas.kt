package app.carrom.p2p.game

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import app.carrom.p2p.look.BoardPlan
import app.carrom.p2p.look.Kit
import app.carrom.p2p.look.ease
import app.carrom.p2p.look.man
import app.carrom.p2p.look.rememberBoard
import app.carrom.p2p.look.rememberKit
import app.carrom.p2p.ui.Ink
import carrom.core.rules.GameState
import carrom.core.rules.QUEEN_COVERED
import carrom.core.rules.QUEEN_ON_BOARD
import carrom.core.rules.Rules
import carrom.core.sim.BLACK
import carrom.core.sim.COIN_COUNT
import carrom.core.sim.HALF_BOARD
import carrom.core.sim.MAX_SHOT_SPEED
import carrom.core.sim.Preview
import carrom.core.sim.STRIKER
import carrom.core.sim.STRIKER_RADIUS
import carrom.core.sim.WHITE
import carrom.core.sim.baselineY
import kotlin.math.sqrt

/**
 * Maps board centimetres (origin at the centre, white's baseline at negative
 * y) to pixels. With [flipped] the board is turned half a circle so black's
 * baseline is at the bottom; nothing in the simulation knows about that.
 */
class BoardLayout(val size: Size, val flipped: Boolean) {
    val side = minOf(size.width, size.height)
    val scale = (side / BoardPlan.SPAN_CM).toFloat()
    val centre = Offset(size.width / 2f, size.height / 2f)
    private val sign = if (flipped) -1f else 1f

    fun x(boardX: Double): Float = centre.x + sign * (boardX * scale).toFloat()
    fun y(boardY: Double): Float = centre.y - sign * (boardY * scale).toFloat()
    fun at(boardX: Double, boardY: Double) = Offset(x(boardX), y(boardY))
    fun px(cm: Double): Float = (cm * scale).toFloat()

    fun boardX(pixelX: Float): Double = (sign * (pixelX - centre.x) / scale).toDouble()
    fun boardY(pixelY: Float): Double = (-sign * (pixelY - centre.y) / scale).toDouble()
}

/**
 * The board with a live match on it. The board itself is one picture, painted
 * once for this size away from the main thread. It is the same seen from
 * either baseline, so it never has to be turned and the lamp stays where it
 * is. The men are ready-made pictures laid over it each frame. Without [aim]
 * it is only to be watched.
 */
@Composable
fun BoardView(controller: GameController, modifier: Modifier = Modifier, aim: Boolean = true) {
    BoxWithConstraints(
        modifier.aspectRatio(1f).semantics {
            controller.revision
            contentDescription = spoken(controller.session.state)
        },
    ) {
        val side = if (constraints.hasBoundedWidth) minOf(constraints.maxWidth, constraints.maxHeight) else 0
        val board by rememberBoard(side)
        val kit by rememberKit(BoardPlan(maxOf(side, 1)).unit)
        // The empty board never changes, so it keeps its own layer and is not
        // repainted while the men move over it.
        Canvas(Modifier.fillMaxSize().graphicsLayer()) { drawBoard(board) }
        Canvas(Modifier.fillMaxSize().graphicsLayer().then(if (aim) Modifier.aimInput(controller) else Modifier)) {
            controller.tick // redraw on every change
            val layout = BoardLayout(size, controller.flipped)
            controller.boardScale = layout.scale
            kit?.let { drawMatch(layout, controller, it) }
        }
    }
}

/** A board with men on it and nobody playing, for the first screen. */
@Composable
fun StillBoard(state: GameState, modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier.aspectRatio(1f)) {
        val side = if (constraints.hasBoundedWidth) minOf(constraints.maxWidth, constraints.maxHeight) else 0
        val board by rememberBoard(side)
        val kit by rememberKit(BoardPlan(maxOf(side, 1)).unit)
        Canvas(Modifier.fillMaxSize()) {
            drawBoard(board)
            val layout = BoardLayout(size, flipped = false)
            val men = kit ?: return@Canvas
            for (i in 0 until COIN_COUNT) {
                if (!state.pocketed[i]) man(men, i, layout.at(state.x[i], state.y[i]))
            }
        }
    }
}

/** What a screen reader says the board holds. */
private fun spoken(state: GameState): String {
    val queen = when {
        state.queen == QUEEN_ON_BOARD -> "The queen is on the board."
        state.queen == QUEEN_COVERED -> "The queen is ${if (state.queenOwner == WHITE) "white" else "black"}'s."
        else -> "The queen is down and waits to be covered."
    }
    return "Carrom board. ${state.onBoard(WHITE)} white and ${state.onBoard(BLACK)} black on it. $queen"
}

// ---------------------------------------------------------------- the board

private fun DrawScope.drawBoard(board: ImageBitmap?) {
    if (board != null) {
        drawImage(board, dstSize = IntSize(size.width.toInt(), size.height.toInt()))
        return
    }
    // For the moment it takes to paint: plain wood in a plain frame, where they will be.
    val l = BoardLayout(size, flipped = false)
    val outer = l.px(HALF_BOARD + BoardPlan.FRAME_CM)
    val inner = l.px(HALF_BOARD)
    drawRect(Ink.Plum, l.centre - Offset(outer, outer), Size(outer * 2, outer * 2))
    drawRect(Ink.Birch, l.centre - Offset(inner, inner), Size(inner * 2, inner * 2))
}

// ------------------------------------------------------------------- a match

private fun DrawScope.drawMatch(l: BoardLayout, controller: GameController, kit: Kit) {
    val session = controller.session
    val state = session.state
    val world = session.world
    val scene = controller.scene
    val now = controller.clock

    // Men on their way down a pocket, under everything else.
    for (flight in scene.flights) {
        if (!flight.sinks) continue
        val from = flight.from as Place.OnBoard
        val to = flight.to as Place.OnBoard
        val t = ease(flight.progress(now))
        val at = l.at(from.x + (to.x - from.x) * t, from.y + (to.y - from.y) * t)
        man(kit, flight.body, at, scale = 1f - 0.42f * t, alpha = 1f - t * t)
    }

    if (world != null) {
        for (i in 0 until COIN_COUNT) {
            if (world.live[i]) man(kit, i, l.at(world.x[i], world.y[i]))
        }
        if (world.live[STRIKER]) man(kit, STRIKER, l.at(world.x[STRIKER], world.y[STRIKER]))
    } else {
        for (i in 0 until COIN_COUNT) {
            // One being carried back is drawn by whoever carries it, until it lands.
            if (!state.pocketed[i] && !scene.carried(i)) man(kit, i, l.at(state.x[i], state.y[i]))
        }
    }

    if (world != null || state.isOver) return

    // The striker comes back to the line from wherever the last shot left it.
    val left = scene.strikerLeft()
    val home = ease(scene.strikerHome(now))
    fun resting(sx: Double, by: Double): Offset {
        val to = l.at(sx, by)
        if (left == null || controller.pulling) return to
        val from = l.at(left.x, left.y)
        return Offset(from.x + (to.x - from.x) * home, from.y + (to.y - from.y) * home)
    }

    val mover = state.toMove
    val by = baselineY(mover)
    if (session.isLocalTurn()) {
        val sx = controller.strikerX
        val ready = session.canShoot()
        val at = resting(sx, by)
        if (ready && !controller.pulling) {
            // A soft ring says: this is yours to move.
            drawCircle(Ink.Marigold.copy(alpha = 0.45f * home), l.px(STRIKER_RADIUS * 1.55), at, style = Stroke(l.px(0.24)))
        }
        if (controller.pulling) {
            val shot = controller.pendingShot()
            // The finger may be well below the board by full power, so the
            // pull is drawn to a scale that keeps it on the wood: a short
            // tail behind the striker that grows with the power.
            val length = sqrt(controller.pullX * controller.pullX + controller.pullY * controller.pullY)
            val shown = if (length < GameController.MIN_PULL_CM) {
                length
            } else {
                STRIKER_RADIUS + 0.8 + PULL_TAIL_CM * controller.pullFraction
            }
            val k = if (length > 0.0) shown / length else 0.0
            val pull = l.at(sx + controller.pullX * k, by + controller.pullY * k)
            drawLine(
                color = (if (shot != null) Ink.Plum else Ink.Line).copy(alpha = if (shot != null) 0.75f else 0.3f),
                start = l.at(sx, by),
                end = pull,
                strokeWidth = l.px(0.5),
                cap = StrokeCap.Round,
            )
            drawCircle(Ink.Plum.copy(alpha = if (shot != null) 0.75f else 0.3f), l.px(0.9), pull)
            if (shot != null) drawGuide(l, state, sx, by, shot.vx, shot.vy, strong = true)
        }
        man(kit, STRIKER, at, alpha = if (ready) 1f else 0.55f)
    } else {
        val aim = session.remoteAim
        val sx = Rules.nearestStrikerSpot(state, mover, aim?.strikerX ?: 0.0)
        if (aim != null && aim.pulling && (aim.vx != 0.0 || aim.vy != 0.0)) {
            drawGuide(l, state, sx, by, aim.vx, aim.vy, strong = false)
        }
        man(kit, STRIKER, resting(sx, by), alpha = if (session.connected) 1f else 0.5f)
    }
}

/**
 * The line a shot would take: dots from the striker to the first thing it
 * would touch, an outline of the striker at that point, and then what the
 * touch does. A struck coin gets a line the way it will leave, and the
 * striker one the way it comes off the coin or the cushion, each longer the
 * more speed it carries. Dot spacing tightens with power, and a ring round
 * the striker fills up.
 */
private fun DrawScope.drawGuide(l: BoardLayout, state: GameState, sx: Double, sy: Double, vx: Double, vy: Double, strong: Boolean) {
    val speed = sqrt(vx * vx + vy * vy)
    if (speed <= 0.0) return
    val dx = vx / speed
    val dy = vy / speed
    val power = (speed / MAX_SHOT_SPEED).toFloat().coerceIn(0f, 1f)
    val touch = preview
    Preview.of(state.x, state.y, state.pocketed, sx, sy, dx, dy, touch)
    // Only the first stretch of the striker's path is shown, longer for a harder
    // shot, and never past the first thing it would touch.
    val reach = minOf(touch.distance, STRIKER_RADIUS + GUIDE_CM + GUIDE_POWER_CM * power)
    val colour = if (strong) Ink.Plum else Ink.Line
    val alpha = if (strong) 0.9f else 0.55f

    val start = l.at(sx + dx * STRIKER_RADIUS, sy + dy * STRIKER_RADIUS)
    val end = l.at(sx + dx * reach, sy + dy * reach)
    val gap = l.px(1.9 - 0.9 * power)
    drawLine(
        color = colour.copy(alpha = alpha),
        start = start,
        end = end,
        strokeWidth = l.px(0.34),
        cap = StrokeCap.Round,
        pathEffect = PathEffect.dashPathEffect(floatArrayOf(l.px(0.02), gap)),
    )

    if (strong) {
        val ring = l.px(STRIKER_RADIUS * 1.5)
        val centre = l.at(sx, sy)
        drawArc(
            color = lerpColour(Ink.Marigold, Ink.Lac, power),
            startAngle = -90f,
            sweepAngle = 360f * power,
            useCenter = false,
            topLeft = centre - Offset(ring, ring),
            size = Size(ring * 2, ring * 2),
            style = Stroke(l.px(0.5), cap = StrokeCap.Round),
        )
    }
}

/** Reused for every frame of aiming. Drawing happens on one thread. */
private val preview = Preview()

/** How much of the striker's path the aim line shows on the softest shot, and how much more at full power. */
private const val GUIDE_CM = 7.0
private const val GUIDE_POWER_CM = 9.0

/** How long the drawn pull grows to at full power, in board centimetres. */
private const val PULL_TAIL_CM = 8.0

private fun lerpColour(a: Color, b: Color, t: Float): Color = Color(
    red = a.red + (b.red - a.red) * t,
    green = a.green + (b.green - a.green) * t,
    blue = a.blue + (b.blue - a.blue) * t,
    alpha = 1f,
)
