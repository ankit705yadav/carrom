package app.carrom.p2p

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import app.carrom.p2p.data.Invite
import app.carrom.p2p.game.TestScript
import app.carrom.p2p.ui.CarromTheme
import app.carrom.p2p.ui.GameScreen
import app.carrom.p2p.ui.HomeScreen
import app.carrom.p2p.ui.HowToPlayScreen
import app.carrom.p2p.ui.Ink
import app.carrom.p2p.ui.JoinScreen
import app.carrom.p2p.ui.LinkButton
import app.carrom.p2p.ui.NameDialog
import app.carrom.p2p.ui.SettingsScreen
import app.carrom.p2p.ui.Type

class MainActivity : ComponentActivity() {
    private val model: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT))
        if (savedInstanceState == null) handle(intent)
        setContent {
            CarromTheme { App(model, ::shareInvite, ::copyInvite) }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handle(intent)
    }

    override fun onStart() {
        super.onStart()
        model.onStart()
    }

    override fun onStop() {
        // Android closes an app's sockets in the background, so the match
        // lets go of its connection now and takes it up again in onStart.
        if (!isChangingConfigurations) model.onStop()
        super.onStop()
    }

    private fun handle(intent: Intent?) {
        intent ?: return
        // adb shell am start -n app.carrom.p2p/.MainActivity --es show NAME: see scripts/look.sh.
        if (TESTING && intent.getStringExtra("show")?.let { Showcase.open(model, this, it) } == true) return
        val test = if (TESTING) intent.getStringExtra("test") else null
        if (test != null) {
            // adb shell am start -n app.carrom.p2p/.MainActivity --es test host --ei shots 10 --el seed 7
            // test: host, join (with --es ticket), local, resume, leave or free, or
            // say, react or speak with --es text. See scripts/two-device-test.sh.
            intent.getStringExtra("text")?.let { return model.talkForTest(test, it) }
            val script = TestScript(
                stopBoard = intent.getIntExtra("board", 1),
                stopTurn = intent.getIntExtra("shots", 0),
                seed = intent.getLongExtra("seed", 1L),
                rematch = intent.getBooleanExtra("rematch", false),
            )
            model.runTest(test, intent.getStringExtra("ticket"), script)
            return
        }
        // Only invites get here: see the filters in the manifest.
        if (intent.action == Intent.ACTION_VIEW) model.openInvite(intent.dataString)
    }

    private fun shareInvite(ticket: String) {
        val send = Intent(Intent.ACTION_SEND)
            .setType("text/plain")
            .putExtra(Intent.EXTRA_TEXT, Invite.message(ticket))
        startActivity(Intent.createChooser(send, "Send invite with"))
    }

    private fun copyInvite(ticket: String) {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("Carrom invite", Invite.message(ticket)))
    }
}

@Composable
private fun App(model: AppViewModel, onShare: (String) -> Unit, onCopy: (String) -> Unit) {
    val controller = model.controller
    when (model.screen) {
        Screen.JOIN -> {
            BackHandler { model.show(Screen.HOME) }
            JoinScreen(onJoin = model::join, onBack = { model.show(Screen.HOME) })
        }
        Screen.HOW_TO_PLAY -> {
            BackHandler { model.show(Screen.HOME) }
            HowToPlayScreen(onBack = { model.show(Screen.HOME) }, first = model.lessonFirst)
        }
        Screen.SETTINGS -> {
            BackHandler { model.show(Screen.HOME) }
            SettingsScreen(model.name, model.updater, model.selfCheck, model.senses, model.sayings, onName = model::changeName, onBack = { model.show(Screen.HOME) })
        }
        // Keyed, so that a panel left open in one game is not open in the next.
        Screen.GAME -> if (controller != null) key(controller) {
            GameScreen(
                controller,
                version = model.updater.version,
                newer = model.updater.update?.release?.version,
                onVersionsDiffer = model::versionsDiffer,
                onLeave = model::leave,
                onShare = onShare,
                onCopy = onCopy,
            )
        }
        Screen.HOME -> HomeScreen(
            updater = model.updater,
            selfCheck = model.selfCheck,
            onCreate = model::createGame,
            onJoin = { model.show(Screen.JOIN) },
            onLocal = model::passAndPlay,
            onHowTo = { model.show(Screen.HOW_TO_PLAY) },
            onSettings = { model.show(Screen.SETTINGS) },
        )
    }

    if (model.naming) NameDialog(model.name, model::nameTyped)

    if (model.waitingInvite != null) {
        AlertDialog(
            onDismissRequest = { model.answerWaitingInvite(false) },
            containerColor = Ink.Plum,
            titleContentColor = Ink.Ivory,
            textContentColor = Ink.Ivory,
            title = { Text("Join the new game?", style = Type.Heading) },
            text = { Text("You opened an invite while a game is on the table. Joining it ends the game you are in.", style = Type.Body) },
            confirmButton = { LinkButton("Join new game", onClick = { model.answerWaitingInvite(true) }) },
            dismissButton = { LinkButton("Stay here", onClick = { model.answerWaitingInvite(false) }) },
        )
    }
}
