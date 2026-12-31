package app.carrom.p2p

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.carrom.p2p.data.IdentityStore
import app.carrom.p2p.data.Invite
import app.carrom.p2p.data.MatchStore
import app.carrom.p2p.data.Mode
import app.carrom.p2p.data.SavedMatch
import app.carrom.p2p.data.SelfCheck
import app.carrom.p2p.data.Sayings
import app.carrom.p2p.data.Senses
import app.carrom.p2p.data.Updater
import app.carrom.p2p.game.GameController
import app.carrom.p2p.game.Lesson
import app.carrom.p2p.game.TestScript
import carrom.core.net.Emoji
import carrom.net.IrohTransport

enum class Screen { HOME, JOIN, HOW_TO_PLAY, SETTINGS, GAME }

/**
 * Which screen is showing and the match in progress, if any. Outlives the
 * activity across configuration changes, and puts a saved match back on the
 * table when the app starts again after being killed.
 */
class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val identity = IdentityStore(app)
    private val store = MatchStore(app)
    private var visible = false

    val updater = Updater(app, viewModelScope)
    val selfCheck = SelfCheck(app, viewModelScope)
    val senses = Senses(app)
    val sayings = Sayings(app)

    var screen by mutableStateOf(Screen.HOME)
        private set

    var controller by mutableStateOf<GameController?>(null)
        private set

    /** For the pictures taken of every screen: the lesson that How to play opens at. */
    var lessonFirst by mutableStateOf<Lesson?>(null)
        private set

    /** An invite that was opened while another game was on the table. */
    var waitingInvite by mutableStateOf<String?>(null)
        private set

    /** What the player calls themselves, or null if they have never been asked. */
    var name by mutableStateOf(identity.name)
        private set

    /** The name is being asked for. */
    var naming by mutableStateOf(false)
        private set

    /** What the player was about to do when the name was asked for. */
    private var afterNaming: (() -> Unit)? = null

    init {
        store.load()?.let { begin(it.mode, it, it.invite, null) }
    }

    /** Put a ready-made table, or none, on a screen: for looking at the screens, never in play. */
    fun present(table: GameController?, target: Screen, lesson: Lesson? = null) {
        if (!TESTING) return
        lessonFirst = lesson
        controller?.close()
        controller = table
        naming = false
        screen = target
        if (visible) table?.foreground()
    }

    fun show(target: Screen) {
        screen = if (target == Screen.GAME && controller == null) Screen.HOME else target
    }

    fun createGame() = withName { begin(Mode.HOST, null, null, null) }

    fun passAndPlay() = begin(Mode.LOCAL, null, null, null)

    /**
     * Join the game an invite points at. [text] may be the whole invite
     * message, the link, or the bare code. Returns a sentence for the player
     * when it cannot be used, or null when it can.
     */
    fun join(text: String): String? {
        val ticket = Invite.find(text)
            ?: return "That is not an invite. Copy the whole message your friend sent, then tap Paste invite."
        if (IrohTransport.hostIdOf(ticket) == identity.endpointId) {
            return "That is your own invite. Send it to the friend you want to play."
        }
        withName { begin(Mode.GUEST, null, ticket, null) }
        return null
    }

    fun changeName() {
        afterNaming = null
        naming = true
    }

    /** Null when the player backed out. */
    fun nameTyped(text: String?) {
        val next = afterNaming
        afterNaming = null
        naming = false
        if (text == null) return
        identity.name = text
        name = identity.name
        next?.invoke()
    }

    /** A friend sees the name across the table, so it is asked for before the first game with one. */
    private fun withName(then: () -> Unit) {
        if (identity.name == null) {
            afterNaming = then
            naming = true
        } else {
            then()
        }
    }

    /** Leave the game on the table for good. The other player is told. */
    fun leave() {
        controller?.leave()
        controller = null
        store.clear()
        screen = Screen.HOME
    }

    /** An invite link was tapped. */
    fun openInvite(text: String?) {
        val ticket = Invite.find(text) ?: return
        if (controller == null) join(ticket) else waitingInvite = ticket
    }

    fun answerWaitingInvite(accept: Boolean) {
        val ticket = waitingInvite
        waitingInvite = null
        if (accept && ticket != null) join(ticket)
    }

    fun onStart() {
        visible = true
        controller?.foreground()
        // Never while there is a game to disturb, nor under the test scripts.
        if (controller == null && !TESTING) updater.onStart()
        selfCheck.onStart()
    }

    fun onStop() {
        visible = false
        controller?.background()
    }

    /** The two phones turned out to run different versions: find out now whether there is a newer one. */
    fun versionsDiffer() {
        if (!TESTING) updater.look(asked = false)
    }

    override fun onCleared() {
        updater.close()
        controller?.close()
        controller = null
    }

    /** Test builds only: start a match that plays itself, for the automatic checks. */
    fun runTest(mode: String, ticket: String?, script: TestScript) {
        if (!TESTING) return
        when (mode) {
            "host" -> begin(Mode.HOST, null, null, script)
            "local" -> begin(Mode.LOCAL, null, null, script)
            "join" -> Invite.find(ticket)?.let { begin(Mode.GUEST, null, it, script) }
            "resume" -> store.load()?.let { begin(it.mode, it, it.invite, script) }
            "leave" -> leave()
            "free" -> controller?.freeSeat()
        }
    }

    /** [mode] is say, with the [text] to say, react, with the number of one in [Emoji.OLD], or speak, with how many milliseconds to record. */
    fun talkForTest(mode: String, text: String) {
        if (!TESTING) return
        val talking = controller?.talking ?: return
        when (mode) {
            "say" -> talking.say(text)
            "react" -> text.toIntOrNull()?.let(Emoji.OLD::getOrNull)?.let(talking::react)
            "speak" -> talking.recordForTest(text.toLongOrNull() ?: return)
        }
    }

    private fun begin(mode: Mode, resumed: SavedMatch?, invite: String?, test: TestScript?) {
        controller?.close()
        if (resumed == null) store.clear()
        val next = GameController(
            getApplication(), mode, store, identity.secretKey, resumed, invite,
            name = identity.name ?: if (TESTING && test != null) "Tester" else "",
            test = test,
            report = TESTING,
            senses = senses,
            sayings = sayings,
        )
        controller = next
        screen = Screen.GAME
        if (visible) next.foreground()
    }
}
