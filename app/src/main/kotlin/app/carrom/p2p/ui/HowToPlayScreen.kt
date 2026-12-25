package app.carrom.p2p.ui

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
    "Playing a friend" to "Tap Create game and send the invite through any chat app. " +
        "Your friend copies it, opens this app, and taps Join game, then Paste invite. " +
        "The two phones talk to each other directly and nothing is stored anywhere else. " +
        "If either of you switches apps, the game waits and picks up where it stopped. " +
        "If one of you taps Leave, the other is told, and the one who created the game can let somebody else take the seat.",
)

@Composable
fun HowToPlayScreen(onBack: () -> Unit) {
    Column(
        Modifier
            .fillMaxSize()
            .background(Ink.Cloth)
            .safeDrawingPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 20.dp),
    ) {
        LinkButton("Back", onBack)
        Spacer(Modifier.height(12.dp))
        Text("How to play", style = Type.Heading, color = Ink.Ivory)
        for ((title, text) in Sections) {
            Spacer(Modifier.height(24.dp))
            Text(title, style = Type.Name, color = Ink.Marigold)
            Spacer(Modifier.height(6.dp))
            Text(text, style = Type.Body, color = Ink.Ivory)
        }
        Spacer(Modifier.height(24.dp))
    }
}
