package app.carrom.p2p.ui

import android.graphics.Paint
import android.view.WindowManager
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogWindowProvider
import app.carrom.p2p.data.Lines
import app.carrom.p2p.data.QrCode
import app.carrom.p2p.data.Reactions
import app.carrom.p2p.data.Senses
import carrom.core.net.Emoji
import carrom.core.net.Names
import kotlin.math.floor

/** Asks what the player is called. [onDone] hears the name, or null if they backed out. */
@Composable
fun NameDialog(current: String?, onDone: (String?) -> Unit) {
    var typed by rememberSaveable { mutableStateOf(current.orEmpty()) }
    val fit = Names.clean(typed)
    val done = { if (fit.isNotEmpty()) onDone(fit) }
    AlertDialog(
        onDismissRequest = { onDone(null) },
        containerColor = Ink.Plum,
        titleContentColor = Ink.Ivory,
        textContentColor = Ink.Ivory,
        title = { Text("Your name", style = Type.Heading) },
        text = {
            Column {
                Text("Your friend sees it on their side of the table. Nobody else does.", style = Type.Body)
                Spacer(Modifier.height(14.dp))
                OutlinedTextField(
                    value = typed,
                    onValueChange = { typed = it.take(Names.MAX) },
                    singleLine = true,
                    textStyle = Type.Name,
                    colors = onLacquer(),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { done() }),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                )
            }
        },
        confirmButton = { LinkButton(if (fit.isEmpty()) "Type a name" else "Save name", onClick = done) },
        dismissButton = { LinkButton("Cancel", onClick = { onDone(null) }) },
    )
}

/** Colours for writing on lacquer. */
@Composable
private fun onLacquer() = OutlinedTextFieldDefaults.colors(
    focusedTextColor = Ink.Ivory,
    unfocusedTextColor = Ink.Ivory,
    cursorColor = Ink.Marigold,
    focusedBorderColor = Ink.Marigold,
    unfocusedBorderColor = Ink.Ivory.copy(alpha = 0.7f),
    focusedLabelColor = Ink.Marigold,
    unfocusedLabelColor = Ink.Ivory,
)

/** One of the player's own lines for the chat. Answers with what was written, with nothing to remove it, or null when dismissed. */
@Composable
fun LineDialog(current: String?, onDone: (String?) -> Unit) {
    // Ready to be added to, with the cursor behind what is there.
    var typed by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(current.orEmpty().let { TextFieldValue(it, TextRange(it.length)) }) }
    val fine = Lines.clean(typed.text) != null
    val done = { if (fine) onDone(typed.text) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    AlertDialog(
        onDismissRequest = { onDone(null) },
        containerColor = Ink.Plum,
        titleContentColor = Ink.Ivory,
        textContentColor = Ink.Ivory,
        title = { Text(if (current == null) "A new line" else "Change this line", style = Type.Heading) },
        text = {
            OutlinedTextField(
                value = typed,
                onValueChange = { typed = if (it.text.length <= Lines.LONGEST) it else it.copy(text = it.text.take(Lines.LONGEST)) },
                singleLine = true,
                textStyle = Type.Body,
                colors = onLacquer(),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { done() }),
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).focusRequester(focus),
            )
        },
        confirmButton = { LinkButton(if (fine) "Save line" else "Type a line", onClick = done) },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                if (current != null) LinkButton("Remove", onClick = { onDone("") })
                LinkButton("Cancel", onClick = { onDone(null) })
            }
        },
    )
}

/** Another emoji for the place of [current]. Answers with it as soon as it is chosen, or null when dismissed. */
@Composable
fun ReactionDialog(current: String, onDone: (String?) -> Unit) {
    // An older phone does not have a picture for every one of them.
    val many = remember { Paint().let { p -> Reactions.MANY.filter(p::hasGlyph) } }
    var typed by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = { onDone(null) },
        containerColor = Ink.Plum,
        titleContentColor = Ink.Ivory,
        textContentColor = Ink.Ivory,
        title = { Text("Change $current", style = Type.Heading) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                for (row in many.chunked(6)) {
                    Row(Modifier.fillMaxWidth()) {
                        for (emoji in row) {
                            Box(
                                Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .then(if (emoji == current) Modifier.background(Ink.Marigold) else Modifier)
                                    .clickable(role = Role.Button) { onDone(emoji) }
                                    .clearAndSetSemantics {
                                        contentDescription = emoji
                                        role = Role.Button
                                        onClick {
                                            onDone(emoji)
                                            true
                                        }
                                    },
                                contentAlignment = Alignment.Center,
                            ) { EmojiView(emoji, 34.dp) }
                        }
                        repeat(6 - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = typed,
                    onValueChange = { text -> Emoji.first(text)?.let(onDone) ?: run { typed = text.take(Lines.LONGEST) } },
                    label = { Text("Any other, from your keyboard") },
                    supportingText = if (typed.isBlank()) null else { { Text("That is not an emoji.", style = Type.Small, color = Ink.Ivory) } },
                    singleLine = true,
                    textStyle = Type.Body,
                    colors = onLacquer(),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = { LinkButton("Cancel", onClick = { onDone(null) }) },
    )
}

/**
 * The invite for whoever is close enough to point a camera at it. Dark on
 * white, with no lacquer near it and the screen turned right up: a camera has
 * no patience with decoration. It goes when the friend is in, as the lobby does.
 */
@Composable
fun CodeDialog(link: String, onDone: () -> Unit) = Dialog(onDismissRequest = onDone) {
    val view = LocalView.current
    LaunchedEffect(view) {
        val window = (view.parent as? DialogWindowProvider)?.window
        window?.attributes = window.attributes.apply { screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_FULL }
    }
    val code = remember(link) { QrCode(link) }
    Column(
        Modifier.widthIn(max = 420.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color.White).verticalScroll(rememberScrollState()).padding(vertical = 18.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            "Point your friend's camera here", style = Type.Heading, color = Ink.PlumDeep, textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 18.dp).semantics { heading() },
        )
        Canvas(Modifier.fillMaxWidth().aspectRatio(1f).semantics { contentDescription = "The invite as a code for a camera" }) {
            // Whole pixels, or the edges blur.
            val field = floor(size.width / (code.size + 2 * QrCode.MARGIN))
            val from = floor((size.width - field * code.size) / 2)
            for (y in 0 until code.size) for (x in 0 until code.size) {
                if (code.isDark(x, y)) drawRect(Ink.PlumDeep, Offset(from + x * field, from + y * field), Size(field, field))
            }
        }
        Text(
            "The game starts when your friend joins.", style = Type.Body, color = Ink.PlumDeep, textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 18.dp),
        )
        Spacer(Modifier.height(12.dp))
        OtherButton("Close", onDone, Modifier.padding(horizontal = 18.dp))
    }
}

/** The sounds, without leaving the game to turn them off. [voices] when there is a friend to send any. */
@Composable
fun SoundDialog(senses: Senses, voices: Boolean, onDone: () -> Unit) = AlertDialog(
    onDismissRequest = onDone,
    containerColor = Ink.Plum,
    titleContentColor = Ink.Ivory,
    textContentColor = Ink.Ivory,
    title = { Text("Sound and touch", style = Type.Heading) },
    text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Choice("Sounds of the game", senses.sounds, senses::chooseSounds)
            Choice("A tick in your hand", senses.touch, senses::chooseTouch)
            if (voices) Choice("Play voice notes as they arrive", senses.aloud, senses::chooseAloud)
        }
    },
    confirmButton = { LinkButton("Done", onClick = onDone) },
)

/** Something that is on or off. The whole of the row can be tapped. */
@Composable
private fun Choice(text: String, on: Boolean, onChange: (Boolean) -> Unit) = Row(
    Modifier.fillMaxWidth().heightIn(min = 56.dp).toggleable(on, role = Role.Switch, onValueChange = onChange).padding(vertical = 8.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Text(text, style = Type.Body, modifier = Modifier.weight(1f).padding(end = 14.dp))
    Switch(
        on, onCheckedChange = null,
        colors = SwitchDefaults.colors(
            checkedThumbColor = Ink.PlumDeep, checkedTrackColor = Ink.Marigold, checkedBorderColor = Ink.Marigold,
            uncheckedThumbColor = Ink.Quiet, uncheckedTrackColor = Ink.PlumDeep, uncheckedBorderColor = Ink.Quiet,
        ),
    )
}
