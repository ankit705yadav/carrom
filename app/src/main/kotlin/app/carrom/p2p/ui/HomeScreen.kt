package app.carrom.p2p.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.unit.dp
import app.carrom.p2p.game.StillBoard
import carrom.core.rules.Rules

@Composable
fun HomeScreen(
    onCreate: () -> Unit,
    onJoin: () -> Unit,
    onLocal: () -> Unit,
    onHowTo: () -> Unit,
) {
    val rack = remember { Rules.newMatch(1L) }
    BoxWithConstraints(Modifier.fillMaxSize().background(Ink.Cloth).clipToBounds()) {
        // The board itself is the picture: racked up, turned a little, running
        // off the top corner as if you had just sat down at it.
        val board = maxWidth * 1.28f
        val clearance = maxHeight * 0.34f
        StillBoard(
            rack,
            Modifier
                .align(Alignment.TopStart)
                .offset(x = maxWidth * 0.14f, y = -board * 0.36f)
                .requiredSize(board)
                .rotate(-17f),
        )
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(0.30f to Ink.Cloth.copy(alpha = 0f), 0.62f to Ink.Cloth),
            ),
        )
        Column(
            Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.Bottom,
        ) {
            Spacer(Modifier.height(clearance))
            Text("Carrom", style = Type.Title, color = Ink.Ivory)
            Spacer(Modifier.height(8.dp))
            Text(
                "Play a friend anywhere, phone to phone. No account to make.",
                style = Type.Body,
                color = Ink.Quiet,
                modifier = Modifier.fillMaxWidth(0.86f),
            )
            Spacer(Modifier.height(28.dp))
            MainButton("Create game", onCreate)
            Spacer(Modifier.height(12.dp))
            OtherButton("Join game", onJoin)
            Spacer(Modifier.height(12.dp))
            OtherButton("Pass and play", onLocal)
            Spacer(Modifier.height(4.dp))
            LinkButton("How to play", onHowTo)
        }
    }
}
