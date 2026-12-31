package app.carrom.p2p.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import app.carrom.p2p.data.Invite
import app.carrom.p2p.data.Mode
import app.carrom.p2p.game.BoardLayout
import app.carrom.p2p.game.BoardView
import app.carrom.p2p.game.GameController
import app.carrom.p2p.game.GameLoop
import app.carrom.p2p.game.Place
import app.carrom.p2p.game.Scene
import app.carrom.p2p.game.StrikerSlider
import app.carrom.p2p.game.Talking
import app.carrom.p2p.game.watch
import app.carrom.p2p.look.ease
import app.carrom.p2p.look.man
import app.carrom.p2p.look.rememberKit
import carrom.core.rules.GameState
import carrom.core.rules.QUEEN_COVERED
import carrom.core.rules.QUEEN_PENDING
import carrom.core.rules.QueenEvent
import carrom.core.rules.SEAT_HOST
import carrom.core.rules.ShotSummary
import carrom.core.sim.COINS_PER_SIDE
import carrom.core.sim.COIN_COUNT
import carrom.core.sim.COIN_RADIUS
import carrom.core.sim.QUEEN
import carrom.core.sim.WHITE
import carrom.core.sim.ownerOf
import carrom.net.IrohTransport
import carrom.net.IrohTransport.Status
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.sin
import kotlinx.coroutines.flow.MutableStateFlow

@Composable
fun GameScreen(
    controller: GameController,
    /** This app's version, and a newer one if one is known to be out. */
    version: String,
    newer: String?,
    onVersionsDiffer: () -> Unit,
    onLeave: () -> Unit,
    onShare: (String) -> Unit,
    onCopy: (String) -> Unit,
) {
    controller.revision // recompose whenever the match changes
    GameLoop(controller)

    val view = LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }

    val transport = controller.transport
    val idle = remember { MutableStateFlow<Status>(Status.Idle) }
    val none = remember { MutableStateFlow<String?>(null) }
    val status by (transport?.status ?: idle).collectAsState()
    val ticket by (transport?.ticket ?: none).collectAsState()

    val session = controller.session
    val joining = controller.mode == Mode.GUEST && !controller.everConnected
    // A host with nobody in the other seat goes on waiting for somebody who can play.
    val differ = session.versionMismatch && !controller.inLobby && !controller.seatFree
    LaunchedEffect(differ) {
        if (differ) onVersionsDiffer()
    }

    var confirmLeave by rememberSaveable { mutableStateOf(false) }
    // Nothing is lost by going when there is no game yet, or none any more.
    val leave = { if (joining || (controller.mode == Mode.GUEST && session.peerLeft)) onLeave() else confirmLeave = true }
    BackHandler { leave() }

    // Not clear of the keyboard: the table keeps its size behind it, and only the chat moves up.
    Box(Modifier.fillMaxSize().felt().windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout))) {
        when {
            controller.inLobby -> Lobby(controller, status, ticket, onShare, onCopy, onClose = leave)
            differ -> DifferentVersions(version, newer, onClose = leave)
            joining -> Joining(controller, status, onClose = leave)
            else -> Table(controller, status, onLeave = leave, onShare = onShare)
        }
    }

    if (confirmLeave) {
        AlertDialog(
            onDismissRequest = { confirmLeave = false },
            containerColor = Ink.Plum,
            titleContentColor = Ink.Ivory,
            textContentColor = Ink.Ivory,
            title = { Text("Leave this game?", style = Type.Heading) },
            text = {
                Text(
                    when {
                        controller.mode == Mode.LOCAL -> "The board and the score will be cleared."
                        controller.inLobby -> "Your friend will not be able to join until you create a game again."
                        session.peerLeft || controller.seatFree -> "The board and the score will be cleared."
                        else -> "The board and the score will be cleared, and ${friend(controller)} will be told you have left. " +
                            "To take a break instead, switch to another app: the game waits for you."
                    },
                    style = Type.Body,
                )
            },
            confirmButton = {
                LinkButton("Leave game", onClick = {
                    confirmLeave = false
                    onLeave()
                })
            },
            dismissButton = { LinkButton("Keep playing", onClick = { confirmLeave = false }) },
        )
    }
}

// --------------------------------------------------------------- the table

@Composable
private fun Table(controller: GameController, status: Status, onLeave: () -> Unit, onShare: (String) -> Unit) {
    controller.revision
    val session = controller.session
    val state = session.state
    val local = controller.mode == Mode.LOCAL
    val bottom = controller.bottomSeat
    val top = 1 - bottom
    var details by rememberSaveable { mutableStateOf(false) }
    var draft by rememberSaveable { mutableStateOf("") }
    var listening by rememberSaveable { mutableStateOf(false) }
    val stage = remember { Stage() }
    val talking = controller.talking
    val chatting = talking?.chatIsOpen == true
    if (chatting) BackHandler { talking?.openChat(false) }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        // On a short screen everything round the board gives up a little height to it.
        val compact = maxHeight < 720.dp
        // On a wide one the board takes the height, and the rest goes beside it.
        val wide = maxWidth > maxHeight * 1.15f
        // With talk along the bottom a short screen has no line to spare for the notice, which goes to the top.
        val tight = compact && !wide && !local
        val bar: @Composable () -> Unit = {
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                LinkButton("Leave", onLeave)
                if (tight) {
                    // Always as high as three lines, so that the board does not change size with what is said here.
                    val line = 16.sp
                    val high = LocalDensity.current.run { (line * 3).toDp() } + 4.dp
                    Box(Modifier.weight(1f).height(high).padding(horizontal = 12.dp), contentAlignment = Alignment.CenterStart) {
                        Text(
                            text = notice(controller),
                            style = Type.Small.copy(lineHeight = line),
                            color = Ink.Ivory,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        )
                    }
                } else {
                    Spacer(Modifier.weight(1f))
                }
                // One of the two is enough there, and trouble with the connection comes first.
                val well = session.connected
                // And the longest sentences need the room of both.
                if (!tight || well && notice(controller).length <= 60) Text(
                    "Board ${state.board}",
                    style = Type.Label,
                    color = Ink.Quiet,
                    modifier = if (tight) Modifier.clickable { details = !details }.padding(vertical = 12.dp) else Modifier,
                )
                if (!local && !(tight && well)) {
                    if (!tight) Spacer(Modifier.width(14.dp))
                    Text(
                        text = connectionWord(controller, status),
                        style = Type.Label,
                        color = if (session.connected) Ink.Quiet else Ink.Marigold,
                        modifier = Modifier.clickable { details = !details }.padding(vertical = 12.dp),
                    )
                }
                controller.senses?.let { senses ->
                    IconButton(if (senses.sounds) "Sound, on" else "Sound, off", onClick = { listening = true }, ink = Ink.Quiet) { speaker(it, senses.sounds) }
                }
            }
            if (details && !local) Details(controller, status)
        }
        val board: @Composable (Modifier) -> Unit = { modifier ->
            Box(modifier, contentAlignment = Alignment.Center) {
                BoardView(controller, Modifier.onGloballyPositioned {
                    stage.board = it.boundsInRoot()
                    stage.whole = it.size.width.toFloat()
                })
                when {
                    state.isOver -> BoardOver(controller, onLeave, onShare)
                    local -> Unit
                    session.peerLeft -> Left(controller, onLeave)
                    controller.seatFree -> SeatFree(controller, onShare)
                    !session.connected -> Away(controller, status)
                }
            }
        }
        // What a player says stands over their own tray, and grows away from the board.
        val near: @Composable (Boolean) -> Unit = { snug ->
            Spoken(talking, mine = true, name = "You", Alignment.Top) { Tray(controller, stage, bottom, nameOf(controller, bottom), snug) }
        }
        val far: @Composable (Boolean) -> Unit = { snug ->
            Spoken(talking, mine = false, name = nameOf(controller, top), Alignment.Bottom) { Tray(controller, stage, top, nameOf(controller, top), snug, turned = local) }
        }
        val room = maxHeight - 76.dp
        val talk: @Composable () -> Unit = {
            if (talking != null) TalkBar(talking, nameOf(controller, top), room, compact,
                // The table goes dark for it, so never when there is something to do or to see there.
                teach = controller.teaches && session.connected && session.synced && !state.isOver && !session.isRolling && !session.isLocalTurn() && !chatting && !details,
                onChat = { talking.openChat(true) })
        }
        val words: @Composable () -> Unit = {
            Text(
                text = notice(controller),
                style = Type.Small,
                color = Ink.Ivory,
                maxLines = if (wide) 6 else 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 44.dp)
                    .semantics { liveRegion = LiveRegionMode.Polite }
                    .padding(horizontal = 24.dp, vertical = if (compact) 2.dp else 4.dp),
            )
        }
        val chat: @Composable (Modifier) -> Unit = { modifier ->
            if (talking != null) ChatPanel(
                talking,
                friend = nameOf(controller, top),
                notice = aside(controller),
                myTurn = session.isLocalTurn() && session.connected,
                draft = draft,
                onDraft = { draft = it },
                onClose = { talking.openChat(false) },
                modifier = modifier.padding(bottom = 6.dp),
            )
        }
        if (chatting && !wide) {
            val density = LocalDensity.current
            // With the keyboard up there is no room for the board. The chat says when it is needed.
            val typing = WindowInsets.ime.getBottom(density) > 0
            // Enough for the buttons and the last things said, and the board has the rest.
            val least = max(240.dp + density.run { Type.Body.lineHeight.toDp() } * 2.5f, maxHeight * 0.36f)
            val widest = maxWidth - 4.dp
            val highest = (maxHeight - least).coerceAtLeast(96.dp)
            Column(Modifier.fillMaxSize().imePadding(), horizontalAlignment = Alignment.CenterHorizontally) {
                if (!typing) {
                    BoardAside(controller, stage, nameOf(controller, top), widest, highest)
                    Spacer(Modifier.height(4.dp))
                }
                chat(Modifier.weight(1f).fillMaxWidth())
            }
        } else if (wide) {
            Row(Modifier.fillMaxSize()) {
                // Over the board, for when a new player is shown the buttons and the rest goes dark.
                Column(Modifier.zIndex(1f).weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.SpaceBetween) {
                    Column {
                        bar()
                        far(true)
                        if (local) StrikerSlider(controller, far = true, compact = true, modifier = Modifier.padding(horizontal = 14.dp))
                    }
                    Column {
                        words()
                        StrikerSlider(controller, compact = true, modifier = Modifier.padding(horizontal = 14.dp))
                        near(true)
                        Spacer(Modifier.height(6.dp))
                        Box(Modifier.zIndex(2f)) { talk() }
                    }
                }
                board(Modifier.fillMaxHeight().aspectRatio(1f).padding(4.dp))
            }
        } else {
            Column(Modifier.fillMaxSize()) {
                bar()
                // What height the board does not need is shared out between the things round it.
                Column(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.SpaceEvenly) {
                    far(compact)
                    // Each player places the striker from their own side of the board.
                    if (local) StrikerSlider(controller, far = true, compact = compact, modifier = Modifier.padding(horizontal = 14.dp))
                    board(Modifier.weight(1f, fill = false).fillMaxWidth().padding(horizontal = 2.dp))
                    StrikerSlider(controller, compact = compact, modifier = Modifier.padding(horizontal = 14.dp))
                    near(compact)
                    if (!tight) words()
                }
                talk()
            }
        }
        Carried(controller, stage, Modifier.fillMaxSize())
        val besideBoard = Modifier.width(maxWidth - maxHeight).height((maxHeight * 0.72f).coerceAtMost(620.dp))
        if (talking != null && wide) AnimatedVisibility(
            chatting,
            Modifier.align(Alignment.BottomStart).imePadding(),
            enter = slideInVertically { it } + fadeIn(),
            exit = slideOutVertically { it } + fadeOut(),
        ) { chat(besideBoard) }
    }
    val senses = controller.senses
    if (listening && senses != null) SoundDialog(senses, voices = !local, onDone = { listening = false })
}

/**
 * The whole board over the chat, only to be watched: whoever wants to shoot
 * closes the chat. It is the same picture as on the table made smaller, so
 * nothing has to be painted again when the chat opens.
 */
@Composable
private fun BoardAside(controller: GameController, stage: Stage, friend: String, widest: Dp, highest: Dp) {
    val density = LocalDensity.current
    val whole = if (stage.whole > 0f) density.run { stage.whole.toDp() } else widest
    val far = min(widest / whole, highest / whole).coerceAtMost(1f)
    // The trays are not on the screen, so nothing can fly to them.
    SideEffect { stage.slots.fill(null) }
    Box(Modifier.size(whole * far), contentAlignment = Alignment.Center) {
        BoardView(controller, Modifier.requiredSize(whole).scale(far).onGloballyPositioned { stage.board = it.boundsInRoot() }, aim = false)
        val talking = controller.talking ?: return@Box
        for (mine in listOf(true, false)) {
            val bubble = watch(talking) { it.bubble(mine) } ?: continue
            BubbleView(talking, bubble, if (mine) "You" else friend, Modifier.align(if (mine) Alignment.BottomCenter else Alignment.TopCenter).padding(12.dp))
        }
    }
}

/** A tray, with whatever its player is saying standing over it. */
@Composable
private fun Spoken(talking: Talking?, mine: Boolean, name: String, from: Alignment.Vertical, tray: @Composable () -> Unit) {
    if (talking == null) return tray()
    val bubble = watch(talking) { it.bubble(mine) }
    Box(Modifier.zIndex(1f)) {
        tray()
        if (bubble != null) BubbleView(talking, bubble, name, Modifier.matchParentSize().wrapContentHeight(from, unbounded = true))
    }
}

/**
 * Where the board and the trays are on the screen, so that a man can be
 * carried from one to the other. Nothing here is watched: it is read while
 * drawing.
 */
internal class Stage {
    var origin = Offset.Zero
    var board = Rect.Zero

    /** How wide the board is when it has the table to itself, in pixels. */
    var whole = 0f

    /** By seat: the middle of each place in the tray, and how big a man lies there. */
    val slots = arrayOfNulls<List<Offset>>(2)
    val radius = FloatArray(2)
}

/** The men in the air between the board and the trays, drawn over everything. */
@Composable
internal fun Carried(controller: GameController, stage: Stage, modifier: Modifier) {
    val kit by rememberKit(controller.boardScale)
    Canvas(modifier.onGloballyPositioned { stage.origin = it.positionInRoot() }) {
        controller.tick
        val men = kit ?: return@Canvas
        val scene = controller.scene
        if (scene.flights.isEmpty() || stage.board.isEmpty) return@Canvas
        val state = controller.session.state
        val layout = BoardLayout(stage.board.size, controller.flipped)
        val now = controller.clock

        fun at(place: Place): Offset? = when (place) {
            is Place.OnBoard -> stage.board.topLeft - stage.origin + layout.at(place.x, place.y)
            is Place.InTray -> stage.slots[state.seatOf(place.colour)]?.getOrNull(place.slot)?.minus(stage.origin)
        }
        fun size(place: Place): Float = when (place) {
            is Place.OnBoard -> men.coin
            is Place.InTray -> stage.radius[state.seatOf(place.colour)]
        }
        for (flight in scene.flights) {
            if (flight.sinks) continue
            val raw = flight.progress(now)
            // One coming out of a pocket is not seen until it starts.
            if (raw <= 0f && flight.from is Place.OnBoard) continue
            val from = at(flight.from) ?: continue
            val to = at(flight.to) ?: continue
            val t = ease(raw)
            val lift = sin(t * PI.toFloat())
            val radius = size(flight.from) + (size(flight.to) - size(flight.from)) * t
            man(
                men,
                flight.body,
                Offset(from.x + (to.x - from.x) * t, from.y + (to.y - from.y) * t - lift * men.coin * 0.5f),
                scale = radius / men.coin * (1f + 0.16f * lift),
                alpha = if (flight.from is Place.OnBoard) (raw * 6f).coerceAtMost(1f) else 1f,
                lifted = lift,
            )
        }
    }
}

private fun nameOf(controller: GameController, seat: Int): String = when {
    controller.mode == Mode.LOCAL -> if (seat == SEAT_HOST) "Player 1" else "Player 2"
    seat == controller.bottomSeat -> "You"
    else -> controller.session.peerName.ifEmpty { "Opponent" }
}

/** The other player, as a sentence names them part of the way through. */
private fun friend(controller: GameController): String = controller.session.peerName.ifEmpty { "your opponent" }

/** The other player, as a sentence that starts with them names them. */
private fun friendFirst(controller: GameController): String = controller.session.peerName.ifEmpty { "Your opponent" }

/**
 * One player's side of the table: who they are, the men they have pocketed
 * lying in a tray, and their score for the session.
 */
@Composable
internal fun Tray(controller: GameController, stage: Stage, seat: Int, name: String, compact: Boolean, turned: Boolean = false) {
    controller.revision
    val state = controller.session.state
    val colour = state.colourOf(seat)
    val down = COINS_PER_SIDE - state.onBoard(colour)
    val toPlay = !state.isOver && state.toMove == colour
    val queenHeld = state.queenOwner == colour && (state.queen == QUEEN_PENDING || state.queen == QUEEN_COVERED)
    val queenSafe = state.queenOwner == colour && state.queen == QUEEN_COVERED
    val colourWord = if (colour == WHITE) "white" else "black"
    val line = when {
        state.isOver -> if (state.winner == colour) "Won this board" else ""
        state.due[colour] > 0 -> "Owes ${state.due[colour]} ${if (state.due[colour] == 1) "coin" else "coins"}"
        queenHeld && !queenSafe -> "Cover the queen"
        toPlay -> "To play"
        else -> ""
    }
    // With one phone between two people the far player reads from the far
    // side. Only the words turn to face them: the tray and the men in it are
    // things on the table, under the same lamp as everything else.
    val facing = if (turned) Modifier.rotate(180f) else Modifier
    // Larger text gets more of the tray, and the men make do with less.
    val roomy = LocalDensity.current.fontScale.coerceIn(1f, 1.5f)
    val bar: @Composable () -> Unit = {
        Box(
            Modifier
                .padding(horizontal = 5.dp)
                .width(5.dp)
                .height(if (compact) 34.dp else 44.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(if (toPlay) Ink.Marigold else Color.Transparent),
        )
    }
    val who: @Composable () -> Unit = {
        Column(facing.widthIn(min = 84.dp, max = 128.dp * roomy).padding(horizontal = 4.dp, vertical = if (compact) 4.dp else 8.dp)) {
            Text(name, style = Type.Name, color = if (toPlay) Ink.Marigold else Ink.Ivory, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(line.ifEmpty { "Plays $colourWord" }, style = Type.Small, color = Ink.Quiet, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
    val score: @Composable () -> Unit = {
        Text(
            state.points[seat].toString(),
            style = Type.Score,
            color = Ink.Ivory,
            textAlign = TextAlign.End,
            modifier = facing.padding(horizontal = 12.dp).widthIn(min = 26.dp).padding(top = 4.dp),
        )
    }
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = if (compact) 2.dp else 4.dp)
            .lacquer(16.dp, lifted = toPlay)
            .semantics(mergeDescendants = true) {
                contentDescription = "$name, $colourWord, $down of $COINS_PER_SIDE coins pocketed, " +
                    "${state.points[seat]} points. $line"
            },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (turned) score() else { bar(); who() }
        BoxWithConstraints(Modifier.weight(1f).height(if (compact) 34.dp else 42.dp)) {
            val places = COINS_PER_SIDE + 1
            val step = constraints.maxWidth.toFloat() / places
            val r = minOf(step * 0.46f, constraints.maxHeight * 0.40f)
            val kit by rememberKit(r / COIN_RADIUS.toFloat())
            // Each player's men line up from their own left.
            fun along(i: Int, width: Float) = if (turned) width - step * (i + 0.5f) else step * (i + 0.5f)
            Canvas(
                Modifier.fillMaxSize().hollow().onGloballyPositioned { here ->
                    stage.slots[seat] = List(places) { here.localToRoot(Offset(along(it, here.size.width.toFloat()), here.size.height / 2f)) }
                    stage.radius[seat] = r
                },
            ) {
                controller.tick // a place fills when its man lands
                val men = kit ?: return@Canvas
                val scene = controller.scene
                fun place(i: Int) = Offset(along(i, size.width), size.height / 2f)
                fun empty(at: Offset, mark: Color) {
                    drawCircle(Ink.Shade.copy(alpha = 0.45f), r * 0.80f, at)
                    drawCircle(mark, r * 0.80f, at, style = Stroke(r * 0.10f))
                }
                for (i in 0 until COINS_PER_SIDE) {
                    if (i < down && !scene.awaited(colour, i)) man(men, if (colour == WHITE) A_WHITE else A_BLACK, place(i))
                    else empty(place(i), Ink.PlumLift.copy(alpha = 0.55f))
                }
                // The last place is the queen's.
                val q = place(places - 1)
                if (queenHeld && !scene.awaited(colour, Scene.QUEEN_SLOT)) {
                    man(men, QUEEN, q)
                    // Until she is covered she can still go back.
                    if (!queenSafe) drawCircle(Ink.Marigold, r * 1.16f, q, style = Stroke(r * 0.14f))
                } else {
                    empty(q, Ink.Lac.copy(alpha = 0.75f))
                }
            }
        }
        if (turned) { who(); bar() } else score()
    }
}

/** Any man of each colour, to draw one by. */
private val A_WHITE = (0 until COIN_COUNT).first { it != QUEEN && ownerOf(it) == WHITE }
private val A_BLACK = (0 until COIN_COUNT).first { it != QUEEN && ownerOf(it) != WHITE }

/** One or two plain sentences about what just happened and what to do now. */
private fun notice(controller: GameController): String {
    val session = controller.session
    val state = session.state
    if (state.isOver) return ""
    val local = controller.mode == Mode.LOCAL
    val last = session.lastSummary?.takeIf { state.turn > 0 }
    val said = if (last != null && !session.isRolling) describe(last, controller) else ""
    val next = when {
        session.isRolling -> ""
        !local && !session.connected -> ""
        session.awaitingResult -> "Checking the board with your opponent."
        local -> if (state.turn == 0) "Place the striker with the slider, then pull back and let go." else ""
        session.isLocalTurn() ->
            if (state.turn == 0 && state.board == 1) "You break. Place the striker with the slider, then pull back and let go."
            else "Your turn."
        else -> if (state.turn == 0) "${friendFirst(controller)} breaks." else "${friendFirst(controller)} is aiming."
    }
    return listOf(said, next).filter { it.isNotEmpty() }.joinToString(" ")
}

/** The same for the top of the chat, where the panels that stand on the board are not seen. */
private fun aside(controller: GameController): String {
    val session = controller.session
    return when {
        session.peerLeft -> "${friendFirst(controller)} left the game."
        session.state.isOver -> winning(controller) + "." + if (session.remoteWantsRematch) " ${friendFirst(controller)} wants another." else ""
        controller.seatFree -> "Waiting for a player."
        !session.connected -> "${friendFirst(controller)} is away."
        else -> notice(controller)
    }
}

private fun describe(shot: ShotSummary, controller: GameController): String {
    val who = when {
        controller.mode == Mode.LOCAL -> if (controller.session.state.seatOf(shot.shooter) == SEAT_HOST) "Player 1" else "Player 2"
        controller.session.localColour() == shot.shooter -> "You"
        else -> friendFirst(controller)
    }
    val back = shot.returned.size
    val coins = if (back == 1) "1 coin comes back" else "$back coins come back"
    return when {
        shot.lastCoinFoul -> "Foul: the last coin went down before the queen. $coins."
        shot.foul && back > 0 -> "Foul: $who pocketed the striker. $coins."
        shot.foul -> "Foul: $who pocketed the striker and ${if (who == "You") "owe" else "owes"} a coin."
        shot.queen == QueenEvent.COVERED -> "$who covered the queen."
        shot.queen == QueenEvent.POCKETED -> "$who pocketed the queen and must cover it next shot."
        shot.queen == QueenEvent.RETURNED -> "The queen was not covered and is back in the centre."
        back > 0 -> "$coins."
        else -> ""
    }
}

// --------------------------------------------------------- over the board

@Composable
private fun Panel(content: @Composable () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth(0.84f)
            .lacquer(20.dp, lifted = true)
            .padding(horizontal = 22.dp, vertical = 20.dp),
    ) { content() }
}

private fun winning(controller: GameController): String {
    val winner = controller.session.state.let { it.seatOf(it.winner) }
    return when {
        controller.mode == Mode.LOCAL -> "${nameOf(controller, winner)} wins the board"
        winner == controller.bottomSeat -> "You won the board"
        else -> "${friendFirst(controller)} won the board"
    }
}

@Composable
private fun BoardOver(controller: GameController, onLeave: () -> Unit, onShare: (String) -> Unit) {
    controller.revision
    val session = controller.session
    val state = session.state
    val local = controller.mode == Mode.LOCAL
    val winnerSeat = state.seatOf(state.winner)
    val points = if (state.lastPoints == 1) "1 point" else "${state.lastPoints} points"
    val left = state.onBoard(1 - state.winner)
    val forQueen = state.lastPoints - left
    val reason = when {
        forQueen > 0 && left > 0 -> "$points: $left for the coins left on the board and $forQueen for the queen."
        forQueen > 0 -> "$points for the queen."
        else -> "$points for the coins left on the board."
    }
    Panel {
        Text(winning(controller), style = Type.Heading, color = Ink.Ivory)
        Spacer(Modifier.height(6.dp))
        Text(reason, style = Type.Body, color = Ink.Ivory)
        Spacer(Modifier.height(14.dp))
        for (seat in listOf(controller.bottomSeat, 1 - controller.bottomSeat)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(nameOf(controller, seat), style = Type.Name, color = Ink.Ivory, modifier = Modifier.weight(1f))
                Text(state.points[seat].toString(), style = Type.Score, color = if (seat == winnerSeat) Ink.Marigold else Ink.Ivory)
            }
        }
        Spacer(Modifier.height(16.dp))
        val host = controller.mode == Mode.HOST
        when {
            local -> MainButton("Play next board", controller::requestRematch)
            session.peerLeft -> {
                Text("${friendFirst(controller)} left the game.", style = Type.Body, color = Ink.Marigold)
                if (host) {
                    Spacer(Modifier.height(10.dp))
                    OtherButton("Let someone else join", controller::freeSeat)
                }
            }
            controller.seatFree -> {
                Text("Whoever joins with your invite plays the next board with you.", style = Type.Body, color = Ink.Marigold)
                Spacer(Modifier.height(10.dp))
                val ticket = controller.ticket
                OtherButton("Share invite", onClick = { ticket?.let(onShare) }, enabled = ticket != null)
            }
            session.localWantsRematch -> Text("Waiting for ${friend(controller)} to agree.", style = Type.Body, color = Ink.Marigold)
            else -> {
                if (session.remoteWantsRematch) {
                    Text("${friendFirst(controller)} wants another board.", style = Type.Body, color = Ink.Marigold)
                    Spacer(Modifier.height(10.dp))
                }
                MainButton("Play next board", controller::requestRematch, enabled = session.connected && session.synced)
            }
        }
        if (local || !(session.peerLeft && !host)) {
            Text(
                "The other player breaks next.",
                style = Type.Small,
                color = Ink.Ivory.copy(alpha = 0.75f),
                modifier = Modifier.padding(top = 10.dp),
            )
        }
        LinkButton("Leave game", onLeave)
    }
}

@Composable
private fun Away(controller: GameController, status: Status) {
    controller.revision
    Panel {
        val failed = status as? Status.Failed
        Text(
            when {
                failed != null -> "Could not connect"
                controller.stalled -> "Still trying to reconnect"
                else -> "${friendFirst(controller)} is away"
            },
            style = Type.Heading,
            color = Ink.Ivory,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            when {
                failed != null -> failed.reason
                controller.stalled ->
                    "Make sure both phones are online and ${friend(controller)} has the game open. " +
                        "The board is saved and play carries on as soon as you are connected."
                else -> "The game is paused and picks up by itself when they are back."
            },
            style = Type.Body,
            color = Ink.Ivory,
        )
        if (failed != null) {
            Spacer(Modifier.height(14.dp))
            MainButton("Try again", controller::retry)
        } else if (controller.stalled && controller.mode == Mode.HOST) {
            // A friend who had to install the game again is a new device, and is not let in as the old one.
            Spacer(Modifier.height(10.dp))
            Text(
                "If they cannot get back in, you can let whoever has your invite take their place.",
                style = Type.Small,
                color = Ink.Ivory.copy(alpha = 0.75f),
            )
            LinkButton("Let someone else join", controller::freeSeat)
        }
    }
}

/** The other player said they were leaving, or the host has gone on to another game. */
@Composable
private fun Left(controller: GameController, onLeave: () -> Unit) {
    controller.revision
    Panel {
        Text("${friendFirst(controller)} left the game", style = Type.Heading, color = Ink.Ivory)
        Spacer(Modifier.height(8.dp))
        if (controller.mode == Mode.HOST) {
            Text(
                "The board is kept. They can come back with the same invite, or somebody else can take their place.",
                style = Type.Body,
                color = Ink.Ivory,
            )
            Spacer(Modifier.height(14.dp))
            MainButton("Let someone else join", controller::freeSeat)
            LinkButton("Leave game", onLeave)
        } else {
            Text("This game is over. To play again, join with their invite once they have created a new game.", style = Type.Body, color = Ink.Ivory)
            Spacer(Modifier.height(14.dp))
            MainButton("Leave game", onLeave)
        }
    }
}

/** The host has freed the other seat, and whoever comes with the invite takes the game over as it stands. */
@Composable
private fun SeatFree(controller: GameController, onShare: (String) -> Unit) {
    controller.revision
    val ticket = controller.ticket
    Panel {
        Text("Waiting for a player", style = Type.Heading, color = Ink.Ivory)
        Spacer(Modifier.height(8.dp))
        Text(
            "Whoever joins with your invite takes the other seat, with the board and the score as they stand.",
            style = Type.Body,
            color = Ink.Ivory,
        )
        if (controller.otherVersionCalled) {
            Spacer(Modifier.height(8.dp))
            Text(OTHER_VERSION, style = Type.Body, color = Ink.Marigold)
        }
        Spacer(Modifier.height(14.dp))
        MainButton("Share invite", onClick = { ticket?.let(onShare) }, enabled = ticket != null)
    }
}

private const val OTHER_VERSION = "Someone tried to join with a different version of this game. " +
    "The two phones would not agree on where the coins come to rest, so both need the same one."

private fun connectionWord(controller: GameController, status: Status): String = when {
    controller.session.connected -> "Connected"
    status is Status.Failed || controller.session.peerLeft -> "Not connected"
    controller.seatFree -> "Waiting"
    else -> "Reconnecting"
}

/** Numbers for when something seems off. Opened by tapping the connection word. */
@Composable
private fun Details(controller: GameController, status: Status) {
    controller.tick
    val session = controller.session
    val state: GameState = session.state
    val path = (status as? Status.Connected)?.path ?: status.toString()
    Text(
        "Path: $path\n" +
            "Turn ${state.turn} of board ${state.board}, check ${java.lang.Long.toHexString(state.hash()).takeLast(8)}\n" +
            "Mismatches repaired: ${session.desyncs}. Shots refused: ${session.rejectedShots}.",
        style = Type.Small,
        color = Ink.Quiet,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 6.dp),
    )
}

// ------------------------------------------------ before the game has begun

/**
 * The two phones would not agree on where the coins end up, so there is
 * nothing to show but the way out of it.
 */
@Composable
private fun DifferentVersions(version: String, newer: String?, onClose: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 20.dp)) {
        LinkButton("Leave", onClose)
        Spacer(Modifier.height(12.dp))
        Text("Different versions", style = Type.Heading, color = Ink.Ivory)
        Spacer(Modifier.height(12.dp))
        Text(
            "Your friend's phone has a different version of this game, and the two would not agree " +
                "on where the coins come to rest. Both phones need the same one.",
            style = Type.Body,
            color = Ink.Marigold,
        )
        Spacer(Modifier.height(12.dp))
        Text(
            if (newer != null) "This phone has version $version, and $newer is out. Leave this game and update from the first screen."
            else "This phone has version $version. Settings on the first screen can look for a newer one.",
            style = Type.Body,
            color = Ink.Ivory,
        )
    }
}

@Composable
private fun Lobby(
    controller: GameController,
    status: Status,
    ticket: String?,
    onShare: (String) -> Unit,
    onCopy: (String) -> Unit,
    onClose: () -> Unit,
) {
    controller.revision
    var copied by remember { mutableStateOf(false) }
    var showing by rememberSaveable { mutableStateOf(false) }
    if (showing && ticket != null) CodeDialog(Invite.link(ticket), onDone = { showing = false })
    Column(Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 20.dp)) {
        LinkButton("Close this game", onClose)
        Spacer(Modifier.height(12.dp))
        Text("Invite a friend", style = Type.Heading, color = Ink.Ivory)
        Spacer(Modifier.height(12.dp))
        val failed = status as? Status.Failed
        when {
            failed != null -> {
                Text("Could not get an invite. ${failed.reason}", style = Type.Body, color = Ink.Marigold)
                Spacer(Modifier.height(20.dp))
                MainButton("Try again", controller::retry)
            }
            ticket == null -> {
                Text(
                    if (controller.stalled) "Still getting your invite ready. Check that this phone is online."
                    else "Getting your invite ready.",
                    style = Type.Body,
                    color = Ink.Quiet,
                )
            }
            else -> {
                Text(
                    "Send the invite through any chat app and come back to this screen, or show its code to a friend beside you. " +
                        "The game starts when your friend joins.",
                    style = Type.Body,
                    color = Ink.Quiet,
                )
                Spacer(Modifier.height(28.dp))
                MainButton("Share invite", onClick = { onShare(ticket) })
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    OtherButton("Show code", onClick = { showing = true }, modifier = Modifier.weight(1f))
                    OtherButton(if (copied) "Copied" else "Copy", onClick = {
                        onCopy(ticket)
                        copied = true
                    }, modifier = Modifier.weight(1f))
                }
                Spacer(Modifier.height(28.dp))
                if (controller.otherVersionCalled) {
                    Text(OTHER_VERSION, style = Type.Body, color = Ink.Marigold)
                    Spacer(Modifier.height(16.dp))
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(10.dp).clip(RoundedCornerShape(5.dp)).background(Ink.Marigold))
                    Spacer(Modifier.width(10.dp))
                    Text("Waiting for your friend to join.", style = Type.Body, color = Ink.Ivory)
                }
                Spacer(Modifier.height(8.dp))
                Text("You will play white and shoot first.", style = Type.Small, color = Ink.Quiet)
            }
        }
    }
}

@Composable
private fun Joining(controller: GameController, status: Status, onClose: () -> Unit) {
    controller.revision
    Column(Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 20.dp)) {
        LinkButton("Cancel", onClose)
        Spacer(Modifier.height(12.dp))
        val session = controller.session
        // An older host says the game is full only as it hangs up, which the transport reports.
        val full = session.refused || (status as? Status.Failed)?.reason == IrohTransport.FULL
        val failed = (status as? Status.Failed).takeIf { !full && !session.peerLeft }
        Text(
            when {
                session.peerLeft -> "That game is over"
                full || failed != null -> "Could not join"
                else -> "Joining the game"
            },
            style = Type.Heading,
            color = Ink.Ivory,
        )
        Spacer(Modifier.height(12.dp))
        Text(
            when {
                session.peerLeft -> "Your friend left it or has started another. Go back and join with their invite again."
                full -> "${IrohTransport.FULL} If the seat should be yours, ask your friend to tap " +
                    "Let someone else join on their phone, then try again."
                failed != null -> failed.reason
                controller.stalled ->
                    "Still trying. Make sure your friend has the game open on the invite screen " +
                        "and that both phones are online. If the invite is an old one, ask for a new one."
                else -> "Finding your friend's phone. This usually takes a few seconds."
            },
            style = Type.Body,
            color = if (failed != null || full || session.peerLeft || controller.stalled) Ink.Marigold else Ink.Quiet,
        )
        if ((failed != null || full) && !session.peerLeft) {
            Spacer(Modifier.height(20.dp))
            MainButton("Try again", controller::retry)
        }
    }
}
