package app.carrom.p2p.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.carrom.p2p.data.Lines
import app.carrom.p2p.data.Reactions
import app.carrom.p2p.data.Sayings
import app.carrom.p2p.data.SelfCheck
import app.carrom.p2p.data.Senses
import app.carrom.p2p.data.Updater

@Composable
fun SettingsScreen(name: String?, updater: Updater, selfCheck: SelfCheck, senses: Senses, sayings: Sayings, onName: () -> Unit, onBack: () -> Unit) {
    /** The line being written, or -1. */
    var writing by rememberSaveable { mutableIntStateOf(-1) }
    /** The reaction being changed, or -1. */
    var changing by rememberSaveable { mutableIntStateOf(-1) }
    Column(
        Modifier
            .fillMaxSize()
            .felt()
            .safeDrawingPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 20.dp),
    ) {
        LinkButton("Back", onBack)
        Spacer(Modifier.height(12.dp))
        Text("Settings", style = Type.Heading, color = Ink.Ivory, modifier = Modifier.semantics { heading() })
        Spacer(Modifier.height(24.dp))

        Part(
            "Your name",
            if (name == null) "You have not given one yet. Your friend sees it on their side of the table."
            else "You play as $name. Your friend sees it on their side of the table.",
        ) {
            LinkButton(if (name == null) "Set your name" else "Change your name", onName)
        }

        Part(
            "Sound and touch",
            when {
                senses.sounds && senses.touch -> "You hear the game, and feel a tick in your hand when you shoot."
                senses.sounds -> "You hear the game. The phone does not buzz."
                senses.touch -> "The game is silent. You feel a tick in your hand when you shoot."
                else -> "The game is silent and the phone does not buzz."
            },
        ) {
            LinkButton(if (senses.sounds) "Turn sounds off" else "Turn sounds on", onClick = { senses.chooseSounds(!senses.sounds) })
            LinkButton(if (senses.touch) "Turn buzzing off" else "Turn buzzing on", onClick = { senses.chooseTouch(!senses.touch) })
        }

        Part(
            "Voice notes",
            if (senses.aloud) "A voice note from your friend plays as it arrives, unless the phone is on silent."
            else "A voice note from your friend waits in the chat until you tap it.",
        ) {
            LinkButton(if (senses.aloud) "Do not play them by themselves" else "Play them as they arrive", onClick = { senses.chooseAloud(!senses.aloud) })
        }

        Part("Your reactions", "They open when you tap or hold React during a game. Tap one to change it.") {
            Row(Modifier.widthIn(max = 420.dp).fillMaxWidth()) {
                sayings.reactions.forEachIndexed { n, emoji ->
                    Box(
                        Modifier
                            .weight(1f)
                            .height(60.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { changing = n }
                            .clearAndSetSemantics {
                                contentDescription = "Change $emoji"
                                role = Role.Button
                                onClick {
                                    changing = n
                                    true
                                }
                            },
                        contentAlignment = Alignment.Center,
                    ) { EmojiView(emoji, 42.dp) }
                }
            }
            if (sayings.reactions != Reactions.FIRST) LinkButton("Put the first ones back", onClick = sayings::firstReactions)
        }
        Part("Your lines", "They open when you hold Chat during a game. The first is nearest your thumb. Tap one to change or remove it.") {
            sayings.lines.forEachIndexed { n, line ->
                Text(
                    line,
                    style = Type.Body,
                    color = Ink.Ivory,
                    modifier = Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = "Change") { writing = n }.padding(vertical = 12.dp),
                )
            }
            if (sayings.lines.size < Lines.MOST) LinkButton("Add a line", onClick = { writing = sayings.lines.size })
            if (sayings.lines != Lines.FIRST) LinkButton("Put the first ones back", onClick = sayings::firstLines)
        }
        Part(
            "New versions",
            "You have Carrom ${updater.version}. " + if (updater.looks) {
                "Once a day it asks GitHub whether there is a newer one. Nothing about you or your games is sent."
            } else {
                "It does not look for newer ones by itself."
            },
        ) {
            updater.answer?.let {
                Text(it, style = Type.Body, color = Ink.Ivory, modifier = Modifier.padding(top = 6.dp).semantics { liveRegion = LiveRegionMode.Polite })
            }
            LinkButton("Look now", onClick = { updater.look(asked = true) })
            LinkButton(if (updater.looks) "Do not look by itself" else "Look once a day", onClick = { updater.allowLooking(!updater.looks) })
        }

        Part(
            "This phone",
            "Only your shot is sent to your friend, and each phone works out for itself where the coins stop. " +
                "That needs both to do the sums exactly alike, so each phone tries a fixed run of 500 shots and compares the outcome.",
        ) {
            Text(
                when (selfCheck.result) {
                    SelfCheck.Result.SAME -> "This phone gets the right answer."
                    SelfCheck.Result.DIFFERENT ->
                        "This phone gets a different answer. Games still work: the board is corrected after every shot, " +
                            "so now and then a coin will jump to where your friend's phone put it."
                    SelfCheck.Result.RUNNING -> "Trying the shots now."
                    SelfCheck.Result.UNKNOWN -> "Not tried yet."
                },
                style = Type.Body,
                color = if (selfCheck.result == SelfCheck.Result.DIFFERENT) Ink.Marigold else Ink.Ivory,
                modifier = Modifier.padding(top = 6.dp).semantics { liveRegion = LiveRegionMode.Polite },
            )
            if (selfCheck.result != SelfCheck.Result.RUNNING) LinkButton("Try again", onClick = { selfCheck.run() })
        }
    }
    if (changing >= 0) {
        ReactionDialog(sayings.reactions[changing]) { emoji ->
            if (emoji != null) sayings.changeReaction(changing, emoji)
            changing = -1
        }
    }
    if (writing >= 0) {
        LineDialog(sayings.lines.getOrNull(writing)) { text ->
            if (text != null) sayings.changeLine(writing, text)
            writing = -1
        }
    }
}

@Composable
private fun Part(title: String, text: String, content: @Composable ColumnScope.() -> Unit) = Column(Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
    Text(title, style = Type.Name, color = Ink.Marigold, modifier = Modifier.semantics { heading() })
    Spacer(Modifier.height(6.dp))
    Text(text, style = Type.Body, color = Ink.Quiet)
    Spacer(Modifier.height(4.dp))
    content()
}
