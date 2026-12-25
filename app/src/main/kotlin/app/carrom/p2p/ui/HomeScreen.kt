package app.carrom.p2p.ui

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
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
            Spacer(Modifier.height(if (update != null) 16.dp else 28.dp))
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
    }
}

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
