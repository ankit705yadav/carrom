package app.carrom.p2p.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import app.carrom.p2p.game.Bubble
import app.carrom.p2p.game.Talking
import app.carrom.p2p.game.watch
import carrom.core.match.ChatLine
import carrom.core.net.Chat
import carrom.core.net.Emoji
import carrom.core.net.VoiceNote
import kotlinx.coroutines.delay

/**
 * Along the near edge of the table in a game with a friend: a face to pull,
 * the chat, and the microphone. Each can be held. The faces and the lines
 * most often said open over the finger, which slides to one and lets go, and
 * the microphone listens for as long as it is held. [room] is how much of the
 * screen lies above. If the time is right to [teach], a player new to this is
 * shown it once.
 */
@Composable
fun TalkBar(talking: Talking, friend: String, room: Dp, compact: Boolean, teach: Boolean, onChat: () -> Unit) {
    var pinned by rememberSaveable { mutableStateOf(false) }
    val can = watch(talking) { it.talk.canTalk }
    val faces = rememberHoldMenu { talking.felt }
    val lines = rememberHoldMenu { talking.felt }
    val slide = remember { Slide() }
    val recording = talking.recordingSince != 0L
    val pull = { n: Int ->
        talking.reactions.getOrNull(n)?.let(talking::react)
        pinned = false
    }
    val fit = linesFor(talking.lines, room)
    val high = max(if (compact) 48.dp else 52.dp, LocalDensity.current.run { Type.Label.lineHeight.toDp() } + 10.dp)
    if (pinned) BackHandler { pinned = false }

    // What is being taught, or -1.
    val next = talking.taught.takeIf { teach && can && !recording && (it == 0 || it == 1 && fit.isNotEmpty()) } ?: -1
    val lesson by produceState(-1, next) {
        // Whatever was just sent is seen first.
        value = -1
        if (next >= 0) delay(1_300)
        value = next
    }
    val demo = remember(lesson) { HoldMenu { false } }
    val hand = remember(lesson) { Hand() }
    var faceAt by remember { mutableStateOf(Rect.Zero) }
    var chatAt by remember { mutableStateOf(Rect.Zero) }
    val busy = pinned || faces.held || lines.held
    fun Modifier.asideFrom(step: Int) = if (lesson < 0 || lesson == step) this else alpha(0.3f)

    BoxWithConstraints(Modifier.fillMaxWidth()) {
        // The word goes when there is no room for it. The face says enough.
        val worded = maxWidth >= 380.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
        if (lesson >= 0) Dimmed()
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(top = 2.dp, bottom = if (compact) 4.dp else 8.dp).height(high),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (recording) {
                RecordingStrip(talking, slide, Modifier.weight(1f).fillMaxHeight())
            } else {
                Row(
                    Modifier
                        .fillMaxHeight()
                        .alpha(if (can) 1f else 0.55f)
                        .asideFrom(0)
                        .lacquer(14.dp)
                        .onGloballyPositioned { faceAt = it.boundsInRoot() }
                        .holds(faces, can, onTap = { if (can) pinned = !pinned else talking.tell(talking.silence()) }) {
                            pull(it)
                            talking.learned(0)
                        }
                        .clearAndSetSemantics {
                            role = Role.Button
                            contentDescription = "Send a reaction"
                            onClick {
                                if (can) pinned = !pinned else talking.tell(talking.silence())
                                true
                            }
                            customActions = talking.reactions.mapIndexed { n, emoji ->
                                CustomAccessibilityAction("Send $emoji") {
                                    pull(n)
                                    true
                                }
                            }
                        }
                        .padding(horizontal = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    EmojiView(Emoji.OLD[2], 34.dp)
                    if (worded) Text("React", style = Type.Label, color = Ink.Ivory, modifier = Modifier.padding(start = 6.dp, end = 5.dp, top = 3.dp))
                }
                ChatStrip(
                    talking, friend,
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .asideFrom(1)
                        .lacquer(14.dp)
                        .onGloballyPositioned { chatAt = it.boundsInRoot() }
                        .holds(lines, can && fit.isNotEmpty(), onTap = onChat) { n ->
                            fit.getOrNull(n)?.let(talking::say)
                            talking.learned(1)
                        },
                    onChat,
                )
            }
            Box(Modifier.asideFrom(2)) { MicButton(talking, slide, high) }
        }

        // Laid over whatever is above the bar, which keeps its place.
        val lift = high + 14.dp
        if (pinned || faces.held) Above(lift) { Faces(faces, talking.reactions, pull, Modifier.align(Alignment.BottomStart)) }
        if (lines.held && fit.isNotEmpty()) Above(lift) { Lines(lines, fit, Modifier.align(Alignment.BottomCenter)) }
        if (lesson >= 0 && !busy) {
            val few = fit.takeLast(if (room < 420.dp) LINES_TAUGHT_LOW else LINES_TAUGHT)
            Above(lift) { Teach(lesson, demo, talking.reactions, few, onDone = { talking.learned(lesson) }) }
            HandView(hand, demo, from = { if (lesson == 0) faceAt else chatAt }, to = if (lesson == 0) 2 else (few.size - 2).coerceAtLeast(0))
        }
        if (talking.hint != null && lesson < 0 && !lines.held && !faces.held) Above(lift) { HintView(talking, Modifier.align(Alignment.BottomEnd)) }
    }
}

/** Something standing on top of the bar, without taking any room from it. */
@Composable
private fun BoxScope.Above(lift: Dp, content: @Composable BoxScope.() -> Unit) {
    Box(
        Modifier.matchParentSize().wrapContentHeight(Alignment.Bottom, unbounded = true).padding(start = 12.dp, end = 12.dp, bottom = lift),
        content = content,
    )
}

/** The long strip in the middle of the bar. It shows the last thing said. */
@Composable
private fun ChatStrip(talking: Talking, friend: String, modifier: Modifier, onChat: () -> Unit) {
    val unread = watch(talking) { it.unread }
    val last = watch(talking) { it.talk.chat.lastOrNull() }
    val can = watch(talking) { it.talk.canTalk }
    Row(
        modifier.clearAndSetSemantics {
            role = Role.Button
            contentDescription = if (unread > 0) "Chat, $unread new" else "Chat"
            onClick {
                onChat()
                true
            }
            if (can) customActions = talking.lines.map { line -> CustomAccessibilityAction("Say $line") { talking.say(line) } }
        }.padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("Chat", style = Type.Label, color = Ink.Ivory, modifier = Modifier.padding(top = 3.dp))
        Spacer(Modifier.width(10.dp))
        Text(
            if (last != null) "${if (last.mine) "You" else friend}: ${last.text}" else if (talking.lines.isEmpty()) "" else "Hold for quick lines",
            style = Type.Small,
            color = Ink.Quiet,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (unread > 0) {
            Text(
                if (unread > 99) "99+" else "$unread",
                style = Type.Small,
                fontWeight = FontWeight.Bold,
                color = Ink.PlumDeep,
                modifier = Modifier.padding(start = 8.dp).clip(RoundedCornerShape(11.dp)).background(Ink.Marigold).padding(horizontal = 8.dp, vertical = 1.dp),
            )
        }
    }
}

/** The six faces in a row: to slide along while the button is held, or to tap after it was tapped. */
@Composable
internal fun Faces(menu: HoldMenu, reactions: List<String>, onPull: (Int) -> Unit, modifier: Modifier) {
    Row(modifier.widthIn(max = 400.dp).fillMaxWidth().lacquer(18.dp, lifted = true).padding(horizontal = 8.dp, vertical = 6.dp)) {
        reactions.forEachIndexed { n, emoji ->
            val grown by animateFloatAsState(if (menu.over == n) 1.55f else 1f, spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMedium), label = "face")
            Box(
                Modifier
                    .weight(1f)
                    .height(54.dp)
                    .choice(menu, n)
                    .clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Button) { onPull(n) }
                    .clearAndSetSemantics {
                        contentDescription = "Send $emoji"
                        role = Role.Button
                        onClick {
                            onPull(n)
                            true
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                // Up and out from under the fingertip.
                EmojiView(
                    emoji, 38.dp,
                    Modifier.graphicsLayer {
                        scaleX = grown
                        scaleY = grown
                        translationY = -(grown - 1f) * 52.dp.toPx()
                    },
                )
            }
        }
    }
}

@Composable
internal fun lineHeight(): Dp = max(46.dp, LocalDensity.current.run { Type.Body.lineHeight.toDp() } + 18.dp)

/** As many of the lines as there is room for, from the top down. Those nearest the thumb stay. */
@Composable
private fun linesFor(lines: List<String>, room: Dp): List<String> =
    lines.take(((room - 40.dp) / lineHeight()).toInt().coerceAtLeast(1)).asReversed()

@Composable
internal fun Lines(menu: HoldMenu, lines: List<String>, modifier: Modifier) {
    val each = lineHeight()
    Column(modifier.width(IntrinsicSize.Max).lacquer(18.dp, lifted = true).padding(8.dp)) {
        lines.forEachIndexed { n, line ->
            val on = menu.over == n
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(each)
                    .choice(menu, n)
                    .then(if (on) Modifier.clip(RoundedCornerShape(12.dp)).background(Ink.Marigold) else Modifier)
                    .padding(horizontal = 20.dp),
                contentAlignment = Alignment.CenterStart,
            ) { Text(line, style = Type.Body, color = if (on) Ink.PlumDeep else Ink.Ivory, fontWeight = if (on) FontWeight.Bold else null, maxLines = 1) }
        }
    }
}

/** An emoji as the phone draws it in any message. Its size does not follow the size of the text. */
@Composable
internal fun EmojiView(emoji: String, size: Dp, modifier: Modifier = Modifier) {
    val high = LocalDensity.current.run { (size * 0.80f).toSp() }
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        Text(
            emoji, fontSize = high, lineHeight = high, softWrap = false, overflow = TextOverflow.Visible,
            modifier = Modifier.wrapContentSize(unbounded = true).clearAndSetSemantics {},
        )
    }
}

/** What a player just said or pulled, over their own tray for a moment. Touches go through it. */
@Composable
fun BubbleView(talking: Talking, bubble: Bubble, name: String, modifier: Modifier = Modifier) {
    val pop = remember(bubble) { Animatable(0.4f) }
    LaunchedEffect(bubble) { pop.animateTo(1f, spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMedium)) }
    Box(modifier, contentAlignment = Alignment.Center) {
        Box(
            Modifier
                .graphicsLayer {
                    scaleX = pop.value
                    scaleY = pop.value
                }
                .clearAndSetSemantics {
                    liveRegion = LiveRegionMode.Polite
                    contentDescription = "$name: ${bubble.emoji ?: bubble.text}"
                },
        ) {
            val emoji = bubble.emoji
            if (emoji != null) {
                EmojiView(emoji, 92.dp)
            } else if (bubble.note != null) {
                val playing = watch(talking) { it.playing == bubble.note }
                NoteView(playing, { talking.heard }, bubble.note.note, Ink.PlumDeep, Modifier.width(168.dp).slip(16.dp).padding(horizontal = 14.dp, vertical = 5.dp))
            } else {
                Text(
                    bubble.text,
                    style = Type.Body,
                    color = Ink.PlumDeep,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 300.dp).slip(16.dp).padding(horizontal = 16.dp, vertical = 10.dp),
                )
            }
        }
    }
}

/**
 * The chat, on a slab of its own drawn up from the near edge of the table.
 * The match goes on behind it, and one line keeps saying what it is waiting
 * for.
 */
@Composable
fun ChatPanel(
    talking: Talking,
    friend: String,
    notice: String,
    myTurn: Boolean,
    draft: String,
    onDraft: (String) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val lines = watch(talking) { it.talk.chat.toList() }
    val can = watch(talking) { it.talk.canTalk }
    val silence = watch(talking) { it.silence() }
    val list = rememberLazyListState()
    val slide = remember { Slide() }
    val recording = talking.recordingSince != 0L
    // The list hangs from the bottom, so its first item is the newest.
    LaunchedEffect(lines.lastOrNull()) { list.animateScrollToItem(0) }
    val send = {
        if (Chat.clean(draft) != null && talking.say(draft)) onDraft("")
    }

    Column(
        modifier
            .padding(horizontal = 6.dp)
            // What is touched here is not meant for the table behind it.
            .pointerInput(Unit) {}
            .lacquer(20.dp, lifted = true)
            .padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                notice.ifEmpty { friend },
                style = Type.Small,
                color = if (myTurn) Ink.Marigold else Ink.Ivory,
                fontWeight = if (myTurn) FontWeight.Bold else null,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
            )
            Spacer(Modifier.width(10.dp))
            LinkButton("Close", onClose)
        }
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth().hollow(14.dp).padding(horizontal = 10.dp),
            state = list,
            reverseLayout = true,
            verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.Bottom),
        ) {
            item { Spacer(Modifier.height(2.dp)) }
            items(lines.asReversed(), key = { "${it.mine} ${it.ref}" }) { Said(talking, friend, it, newest = it == lines.last()) }
            if (lines.isEmpty()) {
                item {
                    Text(
                        "Only you and $friend can read this. It goes straight from phone to phone, and is gone once you have both closed the game.",
                        style = Type.Body,
                        color = Ink.Quiet,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                    )
                }
            }
            item { Spacer(Modifier.height(2.dp)) }
        }
        val hint = talking.hint
        if (!can) Text(silence, style = Type.Small, color = Ink.Marigold, modifier = Modifier.padding(top = 8.dp))
        else if (hint != null) HintView(talking, Modifier.padding(top = 8.dp))
        else if (draft.isEmpty() && !recording && talking.lines.isNotEmpty()) Quick(talking.lines, talking::say)
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                OutlinedTextField(
                    value = draft,
                    onValueChange = { onDraft(it.take(Chat.MAX)) },
                    placeholder = { Text("Message", style = Type.Body, color = Ink.Quiet) },
                    singleLine = true,
                    textStyle = Type.Body,
                    shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Ink.Ivory,
                        unfocusedTextColor = Ink.Ivory,
                        cursorColor = Ink.Marigold,
                        focusedBorderColor = Ink.Marigold,
                        unfocusedBorderColor = Ink.Ivory.copy(alpha = 0.7f),
                    ),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { send() }),
                    modifier = Modifier.fillMaxWidth(),
                )
                // Over the box and not instead of it, or the keyboard would close under the thumb.
                if (recording) RecordingStrip(talking, slide, Modifier.matchParentSize())
            }
            Spacer(Modifier.width(8.dp))
            // There is nothing to send while nothing is written, so until then it is the microphone's place.
            if (draft.isEmpty()) {
                MicButton(talking, slide, 56.dp)
            } else {
                val wide = 96.dp * LocalDensity.current.fontScale.coerceIn(1f, 1.6f)
                OtherButton("Send", onClick = send, modifier = Modifier.width(wide), enabled = can && Chat.clean(draft) != null)
            }
        }
    }
}

/** This player's lines lie to the right on birch, the friend's to the left on lacquer. */
@Composable
private fun Said(talking: Talking, friend: String, line: ChatLine, newest: Boolean) {
    val going = watch(talking) { it.talk.isSending(line) }
    val ink = if (line.mine) Ink.PlumDeep else Ink.Ivory
    val slab = if (line.mine) Modifier.slip(14.dp) else Modifier.lacquer(14.dp, lifted = true)
    val who = if (line.mine) "You" else friend
    Column(Modifier.fillMaxWidth(), horizontalAlignment = if (line.mine) Alignment.End else Alignment.Start) {
        if (line.note > 0) {
            val playing = watch(talking) { it.playing == line }
            NoteView(
                playing, { talking.heard }, line.note, ink,
                Modifier
                    .width(220.dp)
                    .then(slab)
                    .clip(RoundedCornerShape(14.dp))
                    .clickable { talking.play(line) }
                    .clearAndSetSemantics {
                        role = Role.Button
                        contentDescription = "$who: voice note, ${VoiceNote.seconds(line.note)} seconds. " + if (playing) "Stop" else "Play"
                        onClick {
                            talking.play(line)
                            true
                        }
                    }
                    .heightIn(min = 48.dp)
                    .padding(horizontal = 14.dp, vertical = 6.dp),
            )
        } else {
            Text(
                line.text,
                style = Type.Body,
                color = ink,
                modifier = Modifier
                    .widthIn(max = 280.dp)
                    .then(slab)
                    .clearAndSetSemantics {
                        contentDescription = "$who: ${line.text}"
                        if (newest && !line.mine) liveRegion = LiveRegionMode.Polite
                    }
                    .padding(horizontal = 14.dp, vertical = 9.dp),
            )
        }
        val coming = watch(talking) { it.fetching == line }
        if (coming) Text("Getting it from $friend", style = Type.Small, color = Ink.Quiet, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
        if (going) Text("Sending", style = Type.Small, color = Ink.Quiet, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
    }
}

/** The lines most often said, to be tapped while nothing is being written. */
@Composable
private fun Quick(lines: List<String>, onSay: (String) -> Unit) {
    LazyRow(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(lines) { line ->
            Box(Modifier.heightIn(min = 48.dp).clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Button) { onSay(line) }, contentAlignment = Alignment.Center) {
                Text(line, style = Type.Small, color = Ink.Ivory, maxLines = 1, modifier = Modifier.lacquer(18.dp).padding(horizontal = 14.dp, vertical = 9.dp))
            }
        }
    }
}
