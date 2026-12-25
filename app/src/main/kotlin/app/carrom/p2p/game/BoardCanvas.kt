package app.carrom.p2p.game

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import app.carrom.p2p.ui.Ink
import carrom.core.rules.GameState
import carrom.core.rules.Rules
import carrom.core.sim.BASELINE_HALF_LENGTH
import carrom.core.sim.BASELINE_Y
import carrom.core.sim.COIN_COUNT
import carrom.core.sim.COIN_MASS
import carrom.core.sim.COIN_RADIUS
import carrom.core.sim.COIN_RESTITUTION
import carrom.core.sim.HALF_BOARD
import carrom.core.sim.MAX_SHOT_SPEED
import carrom.core.sim.POCKET_CENTRE
import carrom.core.sim.POCKET_RADIUS
import carrom.core.sim.Preview
import carrom.core.sim.QUEEN
import carrom.core.sim.STRIKER
import carrom.core.sim.STRIKER_MASS
import carrom.core.sim.STRIKER_RADIUS
import carrom.core.sim.WHITE
import carrom.core.sim.baselineY
import carrom.core.sim.ownerOf
import kotlin.math.sqrt

/** Width of the lacquer frame around the playing surface, in centimetres. */
const val FRAME_CM = 4.2

/**
 * Maps board centimetres (origin at the centre, white's baseline at negative
 * y) to pixels. With [flipped] the board is turned half a circle so black's
 * baseline is at the bottom; nothing in the simulation knows about that.
 */
class BoardLayout(val size: Size, val flipped: Boolean) {
    val side = minOf(size.width, size.height)
    val scale = (side / (2.0 * (HALF_BOARD + FRAME_CM))).toFloat()
    val centre = Offset(size.width / 2f, size.height / 2f)
    private val sign = if (flipped) -1f else 1f

    fun x(boardX: Double): Float = centre.x + sign * (boardX * scale).toFloat()
    fun y(boardY: Double): Float = centre.y - sign * (boardY * scale).toFloat()
    fun at(boardX: Double, boardY: Double) = Offset(x(boardX), y(boardY))
    fun px(cm: Double): Float = (cm * scale).toFloat()

    fun boardX(pixelX: Float): Double = (sign * (pixelX - centre.x) / scale).toDouble()
    fun boardY(pixelY: Float): Double = (-sign * (pixelY - centre.y) / scale).toDouble()
}

/** The board with a live match on it. */
@Composable
fun BoardView(controller: GameController, modifier: Modifier = Modifier) {
    Box(modifier.aspectRatio(1f)) {
        // The empty board never changes, so it keeps its own layer and is not
        // repainted while coins move over it.
        Canvas(Modifier.fillMaxSize().graphicsLayer()) {
            drawBoard(BoardLayout(size, controller.flipped))
        }
        Canvas(Modifier.fillMaxSize().graphicsLayer().aimInput(controller)) {
            controller.tick // redraw on every change
            drawMatch(BoardLayout(size, controller.flipped), controller)
        }
    }
}

/** A board with coins on it and nobody playing, for the home screen. */
@Composable
fun StillBoard(state: GameState, modifier: Modifier = Modifier) {
    Canvas(modifier.aspectRatio(1f)) {
        val layout = BoardLayout(size, flipped = false)
        drawBoard(layout)
        for (i in 0 until COIN_COUNT) {
            if (!state.pocketed[i]) drawBody(layout, i, state.x[i], state.y[i])
        }
    }
}

// ---------------------------------------------------------------- the board

fun DrawScope.drawBoard(l: BoardLayout) {
    val outer = HALF_BOARD + FRAME_CM
    val frameTopLeft = l.centre - Offset(l.px(outer), l.px(outer))
    val frameSize = Size(l.px(outer * 2), l.px(outer * 2))

    // Frame: plum lacquer, lighter along the top edge where the lamp catches it.
    drawRoundRect(
        brush = Brush.verticalGradient(listOf(Ink.PlumLift, Ink.Plum, Ink.PlumDeep), frameTopLeft.y, frameTopLeft.y + frameSize.height),
        topLeft = frameTopLeft,
        size = frameSize,
        cornerRadius = CornerRadius(l.px(3.4)),
    )
    val inlay = outer - FRAME_CM * 0.5
    drawRoundRect(
        color = Ink.Marigold.copy(alpha = 0.55f),
        topLeft = l.centre - Offset(l.px(inlay), l.px(inlay)),
        size = Size(l.px(inlay * 2), l.px(inlay * 2)),
        cornerRadius = CornerRadius(l.px(1.6)),
        style = Stroke(l.px(0.16)),
    )

    // Playing surface.
    val surfaceTopLeft = l.centre - Offset(l.px(HALF_BOARD), l.px(HALF_BOARD))
    val surfaceSize = Size(l.px(HALF_BOARD * 2), l.px(HALF_BOARD * 2))
    drawRect(
        brush = Brush.radialGradient(listOf(Ink.Birch, Ink.Birch, Ink.BirchShade), l.centre, l.px(HALF_BOARD * 1.5)),
        topLeft = surfaceTopLeft,
        size = surfaceSize,
    )
    drawGrain(l)
    // The cushion throws a thin shadow onto the surface.
    drawRect(Ink.PlumDeep.copy(alpha = 0.35f), surfaceTopLeft, surfaceSize, style = Stroke(l.px(0.5)))

    val ink = Ink.Line
    val thin = Stroke(l.px(0.14))
    val bold = Stroke(l.px(0.26))

    // Centre: a ring with compass ticks and the queen's spot.
    drawCircle(ink, l.px(8.5), l.centre, style = bold)
    drawCircle(ink, l.px(7.6), l.centre, style = thin)
    for (k in 0 until 16) {
        // sixteen directions built from two fixed ratios, no trigonometry needed
        val (ux, uy) = DIRECTIONS[k]
        val from = if (k % 2 == 0) 5.4 else 6.5
        drawLine(ink, l.at(ux * from, uy * from), l.at(ux * 7.6, uy * 7.6), l.px(if (k % 4 == 0) 0.26 else 0.14), StrokeCap.Round)
    }
    drawCircle(Ink.Lac, l.px(COIN_RADIUS), l.centre, style = bold)
    drawCircle(Ink.Lac.copy(alpha = 0.18f), l.px(COIN_RADIUS), l.centre)

    // Baselines: two lines per side, closed by a filled dot at each end.
    val inner = BASELINE_Y - COIN_RADIUS
    val outerLine = BASELINE_Y + COIN_RADIUS
    val end = BASELINE_HALF_LENGTH
    for (side in 0 until 4) {
        fun p(along: Double, across: Double): Offset = when (side) {
            0 -> l.at(along, -across)
            1 -> l.at(along, across)
            2 -> l.at(-across, along)
            else -> l.at(across, along)
        }
        drawLine(ink, p(-end, outerLine), p(end, outerLine), l.px(0.26))
        drawLine(ink, p(-end, inner), p(end, inner), l.px(0.14))
        for (s in listOf(-end, end)) {
            drawCircle(Ink.Birch, l.px(COIN_RADIUS), p(s, BASELINE_Y))
            drawCircle(Ink.Lac, l.px(COIN_RADIUS * 0.62), p(s, BASELINE_Y))
            drawCircle(ink, l.px(COIN_RADIUS), p(s, BASELINE_Y), style = bold)
        }
    }

    // Corner lanes pointing at the pockets, and the pockets themselves.
    for (sx in listOf(-1.0, 1.0)) {
        for (sy in listOf(-1.0, 1.0)) {
            val a = 12.0
            val b = 28.6
            drawLine(ink, l.at(sx * a, sy * a), l.at(sx * b, sy * b), l.px(0.2), StrokeCap.Round)
            // arrowhead
            val h = 1.5
            drawLine(ink, l.at(sx * b, sy * b), l.at(sx * (b - h * 1.4), sy * (b - h * 0.2)), l.px(0.2), StrokeCap.Round)
            drawLine(ink, l.at(sx * b, sy * b), l.at(sx * (b - h * 0.2), sy * (b - h * 1.4)), l.px(0.2), StrokeCap.Round)
            drawCircle(ink, l.px(2.3), l.at(sx * a, sy * a), style = thin)
            drawCircle(ink, l.px(0.5), l.at(sx * a, sy * a))

            val pocket = l.at(sx * POCKET_CENTRE, sy * POCKET_CENTRE)
            drawCircle(
                brush = Brush.radialGradient(listOf(Color.Black, Ink.PlumDeep), pocket, l.px(POCKET_RADIUS)),
                radius = l.px(POCKET_RADIUS),
                center = pocket,
            )
            drawCircle(Ink.PlumDeep, l.px(POCKET_RADIUS), pocket, style = Stroke(l.px(0.3)))
        }
    }
}

/** Faint streaks, the same every time, so the surface reads as wood and not paint. */
private fun DrawScope.drawGrain(l: BoardLayout) {
    var seed = 0x2545F491
    fun next(): Double {
        seed = seed * 1103515245 + 12345
        return ((seed ushr 8) and 0xFFFF) / 65535.0
    }
    for (i in 0 until 46) {
        val y = -HALF_BOARD + 0.6 + next() * (HALF_BOARD * 2 - 1.2)
        val x0 = -HALF_BOARD + next() * HALF_BOARD * 1.2
        val x1 = x0 + 12.0 + next() * 46.0
        drawLine(
            color = Ink.BirchShade.copy(alpha = 0.25f + 0.35f * next().toFloat()),
            start = l.at(x0, y),
            end = l.at(minOf(x1, HALF_BOARD), y + (next() - 0.5) * 0.5),
            strokeWidth = l.px(0.08 + next() * 0.14),
            cap = StrokeCap.Round,
        )
    }
}

/** Sixteen evenly spaced unit vectors. */
private val DIRECTIONS: List<Pair<Double, Double>> = run {
    val c = 0.9238795325112867 // cos 22.5°
    val s = 0.3826834323650898 // sin 22.5°
    val d = 0.7071067811865476
    listOf(
        1.0 to 0.0, c to s, d to d, s to c, 0.0 to 1.0, -s to c, -d to d, -c to s,
        -1.0 to 0.0, -c to -s, -d to -d, -s to -c, 0.0 to -1.0, s to -c, d to -d, c to -s,
    )
}

// ------------------------------------------------------------ coins, striker

/** The striker, [r] pixels across its radius. Also the thumb of the slider that places it. */
fun DrawScope.drawStriker(c: Offset, r: Float, alpha: Float = 1f) {
    drawCircle(Color.Black.copy(alpha = 0.28f * alpha), r, c + Offset(r * 0.10f, r * 0.16f))
    drawCircle(Ink.Marigold.copy(alpha = alpha), r, c)
    drawCircle(Ink.Plum.copy(alpha = alpha), r * 0.80f, c, style = Stroke(r * 0.09f))
    drawCircle(Ink.Plum.copy(alpha = alpha), r * 0.36f, c, style = Stroke(r * 0.09f))
    drawCircle(Ink.Plum.copy(alpha = alpha), r * 0.12f, c)
    drawCircle(Color.White.copy(alpha = 0.35f * alpha), r * 0.92f, c, style = Stroke(r * 0.05f))
}

fun DrawScope.drawBody(l: BoardLayout, body: Int, x: Double, y: Double, scale: Float = 1f, alpha: Float = 1f) {
    val c = l.at(x, y)
    if (body == STRIKER) {
        drawStriker(c, l.px(STRIKER_RADIUS) * scale, alpha)
        return
    }
    val r = l.px(COIN_RADIUS) * scale
    val (face, groove) = when {
        body == QUEEN -> Ink.Lac to Color(0xFF8E1630)
        ownerOf(body) == WHITE -> Ink.Ivory to Ink.IvoryShade
        else -> Ink.Charcoal to Ink.CharcoalLift
    }
    drawCircle(Color.Black.copy(alpha = 0.30f * alpha), r, c + Offset(r * 0.10f, r * 0.18f))
    drawCircle(face.copy(alpha = alpha), r, c)
    drawCircle(groove.copy(alpha = alpha), r * 0.90f, c, style = Stroke(r * 0.10f))
    drawCircle(groove.copy(alpha = alpha), r * 0.52f, c, style = Stroke(r * 0.09f))
    drawCircle(groove.copy(alpha = alpha), r * 0.16f, c)
}

// ------------------------------------------------------------------- a match

private fun DrawScope.drawMatch(l: BoardLayout, controller: GameController) {
    val session = controller.session
    val state = session.state
    val world = session.world

    if (world != null) {
        for (i in 0 until COIN_COUNT) {
            if (world.live[i]) drawBody(l, i, world.x[i], world.y[i])
        }
        if (world.live[STRIKER]) drawBody(l, STRIKER, world.x[STRIKER], world.y[STRIKER])
    } else {
        for (i in 0 until COIN_COUNT) {
            if (!state.pocketed[i]) drawBody(l, i, state.x[i], state.y[i])
        }
    }

    // Coins on their way down a pocket.
    for (drop in controller.drops) {
        val t = controller.dropProgress(drop)
        if (t >= 1f) continue
        drawBody(l, drop.body, drop.x, drop.y, scale = 1f - 0.55f * t, alpha = 1f - t)
    }

    if (world != null || state.isOver) return

    val mover = state.toMove
    val by = baselineY(mover)
    if (session.isLocalTurn()) {
        val sx = controller.strikerX
        val ready = session.canShoot()
        if (ready && !controller.pulling) {
            // A soft ring says: this is yours to move.
            drawCircle(Ink.Marigold.copy(alpha = 0.35f), l.px(STRIKER_RADIUS * 1.55), l.at(sx, by), style = Stroke(l.px(0.22)))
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
        drawBody(l, STRIKER, sx, by, alpha = if (ready) 1f else 0.55f)
    } else {
        val aim = session.remoteAim
        val sx = Rules.nearestStrikerSpot(state, mover, aim?.strikerX ?: 0.0)
        if (aim != null && aim.pulling && (aim.vx != 0.0 || aim.vy != 0.0)) {
            drawGuide(l, state, sx, by, aim.vx, aim.vy, strong = false)
        }
        drawBody(l, STRIKER, sx, by, alpha = if (session.connected) 1f else 0.5f)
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
    val reach = touch.distance
    val colour = if (strong) Ink.Plum else Ink.Line
    val alpha = if (strong) 0.9f else 0.55f

    val start = l.at(sx + dx * STRIKER_RADIUS, sy + dy * STRIKER_RADIUS)
    val ex = sx + dx * reach
    val ey = sy + dy * reach
    val end = l.at(ex, ey)
    val gap = l.px(1.9 - 0.9 * power)
    drawLine(
        color = colour.copy(alpha = alpha),
        start = start,
        end = end,
        strokeWidth = l.px(0.34),
        cap = StrokeCap.Round,
        pathEffect = PathEffect.dashPathEffect(floatArrayOf(l.px(0.02), gap)),
    )
    // Where the striker will be at the touch. In a pocket, that is a foul.
    val ghost = if (touch.kind == Preview.POCKET) Ink.Lac else colour
    drawCircle(ghost.copy(alpha = alpha * 0.8f), l.px(STRIKER_RADIUS), end, style = Stroke(l.px(0.18)))

    if (touch.kind == Preview.COIN) {
        val cx = state.x[touch.coin]
        val cy = state.y[touch.coin]
        val run = 3.0 + 8.0 * (touch.coinSpeed / FULL_HIT).coerceIn(0.0, 1.0)
        drawLine(
            color = colour.copy(alpha = alpha),
            start = l.at(cx + touch.coinDirX * COIN_RADIUS, cy + touch.coinDirY * COIN_RADIUS),
            end = l.at(cx + touch.coinDirX * (COIN_RADIUS + run), cy + touch.coinDirY * (COIN_RADIUS + run)),
            strokeWidth = l.px(0.3),
            cap = StrokeCap.Round,
        )
    }
    if (touch.kind != Preview.POCKET && touch.strikerSpeed > 0.02) {
        val run = 2.0 + 6.0 * touch.strikerSpeed.coerceIn(0.0, 1.0)
        drawLine(
            color = colour.copy(alpha = alpha * 0.7f),
            start = l.at(ex + touch.strikerDirX * STRIKER_RADIUS, ey + touch.strikerDirY * STRIKER_RADIUS),
            end = l.at(ex + touch.strikerDirX * (STRIKER_RADIUS + run), ey + touch.strikerDirY * (STRIKER_RADIUS + run)),
            strokeWidth = l.px(0.22),
            cap = StrokeCap.Round,
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(l.px(0.7), l.px(0.7))),
        )
    }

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

/** The speed a coin leaves with when the striker hits it dead centre, as a share of the striker's. */
private const val FULL_HIT = (1.0 + COIN_RESTITUTION) * STRIKER_MASS / (STRIKER_MASS + COIN_MASS)

/** How long the drawn pull grows to at full power, in board centimetres. */
private const val PULL_TAIL_CM = 8.0

private fun lerpColour(a: Color, b: Color, t: Float): Color = Color(
    red = a.red + (b.red - a.red) * t,
    green = a.green + (b.green - a.green) * t,
    blue = a.blue + (b.blue - a.blue) * t,
    alpha = 1f,
)
