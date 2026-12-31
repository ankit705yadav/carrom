package app.carrom.p2p.ui

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import app.carrom.p2p.data.Releases
import app.carrom.p2p.data.SelfCheck
import app.carrom.p2p.data.Update
import app.carrom.p2p.data.Updater
import app.carrom.p2p.game.StillBoard
import carrom.core.rules.Rules

@Composable
fun HomeScreen(
    updater: Updater,
    selfCheck: SelfCheck,
    onCreate: () -> Unit,
    onJoin: () -> Unit,
    onLocal: () -> Unit,
    onHowTo: () -> Unit,
    onSettings: () -> Unit,
) {
    val rack = remember { Rules.newMatch(1L) }
    val words: @Composable () -> Unit = {
        Text("Carrom", style = Type.Title, color = Ink.Ivory)
        Spacer(Modifier.height(8.dp))
        // News takes the place of the welcome, so that nothing else has to move.
        val update = updater.update
        when {
            update != null -> UpdateLine(updater, update)
            selfCheck.result == SelfCheck.Result.DIFFERENT -> Text(
                "This phone works shots out a little differently from others. Games still work. Settings says more.",
                style = Type.Body,
                color = Ink.Marigold,
            )
            else -> Text(
                "Play a friend anywhere, phone to phone. No account to make.",
                style = Type.Body,
                color = Ink.Quiet,
                modifier = Modifier.fillMaxWidth(0.86f),
            )
        }
        Spacer(Modifier.height(if (update != null) 16.dp else 24.dp))
        MainButton("Create game", onCreate)
        Spacer(Modifier.height(12.dp))
        OtherButton("Join game", onJoin)
        Spacer(Modifier.height(12.dp))
        OtherButton("Pass and play", onLocal)
        Spacer(Modifier.height(4.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            LinkButton("How to play", onHowTo)
            LinkButton("Settings", onSettings)
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize().felt().clipToBounds()) {
        if (maxWidth > maxHeight * 1.15f) {
            // A screen on its side: the words down the left, the whole board beside them.
            Row(Modifier.fillMaxSize().safeDrawingPadding(), verticalAlignment = Alignment.CenterVertically) {
                Column(
                    Modifier.width(400.dp).fillMaxHeight().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.Center,
                ) { words() }
                Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                    StillBoard(rack, Modifier.fillMaxHeight(0.86f).rotate(-8f))
                }
            }
        } else {
            // The board itself is the picture: racked up, turned a little, running
            // off the top corner as if you had just sat down at it. It is as big
            // as the room above the words allows.
            // Larger text makes the words taller, and the board must not run under them.
            val larger = (LocalDensity.current.fontScale - 1f).coerceAtLeast(0f)
            val room = (maxHeight - (WORDS_DP + 330 * larger).dp).coerceAtLeast(96.dp)
            val board = (room / 0.62f).coerceAtMost(maxWidth * 1.9f)
            StillBoard(
                rack,
                Modifier
                    .align(Alignment.TopStart)
                    .offset(x = maxWidth - board * 0.673f, y = -board * 0.36f)
                    .requiredSize(board)
                    .rotate(-17f),
            )
            // The clock and the battery are written in white, and birch is pale.
            Box(Modifier.fillMaxWidth().height(64.dp).background(Brush.verticalGradient(listOf(Ink.Shade.copy(alpha = 0.55f), Color.Transparent))))
            Column(
                Modifier
                    .fillMaxSize()
                    .safeDrawingPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.Bottom,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Column(Modifier.widthIn(max = 460.dp)) { words() }
            }
        }
        // On lacquer, because the board runs under it.
        val pages = LocalUriHandler.current
        IconButton(
            "Carrom on GitHub",
            onClick = {
                try {
                    pages.openUri(Releases.REPO)
                } catch (_: IllegalArgumentException) {
                    // A phone without a browser.
                }
            },
            Modifier.align(Alignment.TopEnd).safeDrawingPadding().padding(12.dp).lacquer(24.dp, lifted = true),
        ) { github(it) }
    }
}

/** About how tall the title, the buttons and the links are together, with the bars at the top and bottom of the screen. */
private const val WORDS_DP = 500

/** That there is a new version, and what has become of it since. */
@Composable
private fun UpdateLine(updater: Updater, update: Update) {
    val context = LocalContext.current
    val begin = {
        // Android lets an app install another only once the player has allowed it to, in the settings.
        if (!updater.start()) {
            context.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, "package:${context.packageName}".toUri()))
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            when (update) {
                is Update.Offered -> "Carrom ${update.release.version} is out."
                is Update.Coming -> "Getting Carrom ${update.release.version}: ${update.done}%"
                is Update.Ready -> "Carrom ${update.release.version} is here. Say yes when your phone asks."
                is Update.Failed -> update.why
            },
            style = Type.Body,
            color = Ink.Ivory,
            modifier = Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
        )
        Spacer(Modifier.width(14.dp))
        when (update) {
            is Update.Offered -> LinkButton("Update", begin)
            is Update.Coming -> LinkButton("Stop", updater::stop)
            is Update.Ready, is Update.Failed -> LinkButton("Try again", begin)
        }
        if (update !is Update.Coming) {
            Spacer(Modifier.width(14.dp))
            LinkButton("Later", updater::later)
        }
    }
}
