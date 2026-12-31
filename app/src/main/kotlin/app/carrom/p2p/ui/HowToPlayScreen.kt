package app.carrom.p2p.ui

import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.Alignment
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import app.carrom.p2p.game.Lesson
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

private val Sections = listOf(
    "The aim" to "Pocket all nine of your coins before your opponent pockets theirs. " +
        "One of you plays white, the other black. White shoots first.",
    "Shooting" to "Your striker sits on the line nearest you. Move it left or right with the slider under the board. " +
        "Then put a finger anywhere on the board, drag back the way a catapult pulls, and let go. " +
        "You can also keep your finger on the slider and pull it away from the board to do the same. " +
        "The striker flies the opposite way, harder the further you dragged. " +
        "The dotted line shows the start of its path.",
    "Turns" to "Pocket one of your own coins and you shoot again. Otherwise it is your opponent's turn. " +
        "If you pocket one of their coins it stays down and counts for them.",
    "The queen" to "The red coin is the queen. After you pocket it you must cover it: pocket one of your " +
        "own coins on the same shot or on your very next one. If you don't, the queen goes back to the centre.",
    "Fouls" to "Pocketing the striker is a foul. Any of your coins that went down on that shot come back, " +
        "one more comes back as a penalty, and your turn ends. If you have no coin down yet, you owe one. " +
        "Pocketing your last coin while the queen is still on the board is also a foul.",
    "Winning" to "The board ends when someone has all nine coins down and the queen has been covered. " +
        "The winner scores a point for each coin the loser still has on the board, " +
        "and three more if the winner was the one who covered the queen. " +
        "On the next board the other player is white and breaks.",
    "Playing a friend" to "Tap Create game and send the invite through any chat app, or show its code to a friend beside you. " +
        "Your friend taps the link in it, or points their camera at the code. " +
        "The two phones talk to each other directly and nothing is stored anywhere else. " +
        "If either of you switches apps, the game waits and picks up where it stopped. " +
        "If one of you taps Leave, the other is told, and the one who created the game can let somebody else take the seat.",
)

/** The rule that each part has a board for. */
private val Shown = mapOf("Shooting" to Lesson.SHOT, "Turns" to Lesson.AGAIN, "The queen" to Lesson.QUEEN, "Fouls" to Lesson.FOUL)

/** The screen opens at the top, or with [first] in view. */
@Composable
fun HowToPlayScreen(onBack: () -> Unit, first: Lesson? = null) {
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
        Text("How to play", style = Type.Heading, color = Ink.Ivory, modifier = Modifier.semantics { heading() })
        Spacer(Modifier.height(6.dp))
        Text("Each board below plays its rule once. Tap one to see it again.", style = Type.Body, color = Ink.Quiet)
        for ((title, text) in Sections) {
            Spacer(Modifier.height(24.dp))
            Text(title, style = Type.Name, color = Ink.Marigold, modifier = Modifier.semantics { heading() })
            Spacer(Modifier.height(6.dp))
            Text(text, style = Type.Body, color = Ink.Ivory)
            Shown[title]?.let { lesson ->
                Spacer(Modifier.height(14.dp))
                // Taken out to the edges of the screen, since a board wants all the width there is.
                val here = remember { BringIntoViewRequester() }
                if (lesson == first) LaunchedEffect(Unit) { here.bringIntoView() }
                Column(Modifier.fillMaxWidth().layoutWider(18.dp).bringIntoViewRequester(here), horizontalAlignment = Alignment.CenterHorizontally) {
                    LessonView(lesson)
                    Text(
                        lesson.says,
                        style = Type.Small,
                        color = Ink.Quiet,
                        textAlign = TextAlign.Center,
                        // Said once, by the board above it.
                        modifier = Modifier.widthIn(max = 380.dp).padding(horizontal = 18.dp, vertical = 6.dp).clearAndSetSemantics { },
                    )
                }
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

/** Lets what it holds run [by] past each side of the column it is in. */
private fun Modifier.layoutWider(by: Dp): Modifier = layout { measurable, constraints ->
    val extra = by.roundToPx() * 2
    val placeable = measurable.measure(constraints.copy(minWidth = constraints.minWidth + extra, maxWidth = constraints.maxWidth + extra))
    layout(constraints.maxWidth, placeable.height) { placeable.place(-extra / 2, 0) }
}
