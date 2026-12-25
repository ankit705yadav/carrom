package app.carrom.p2p

import android.app.Application
import android.content.pm.ApplicationInfo
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import app.carrom.p2p.data.IdentityStore
import app.carrom.p2p.data.Invite
import app.carrom.p2p.data.MatchStore
import app.carrom.p2p.data.Mode
import app.carrom.p2p.data.SavedMatch
import app.carrom.p2p.game.GameController
import app.carrom.p2p.game.TestScript
import carrom.net.IrohTransport

enum class Screen { HOME, JOIN, HOW_TO_PLAY, GAME }

/**
 * Which screen is showing and the match in progress, if any. Outlives the
 * activity across configuration changes, and puts a saved match back on the
 * table when the app starts again after being killed.
 */
class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val identity = IdentityStore(app)
    private val store = MatchStore(app)
    private val debuggable = app.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
    private var visible = false

    var screen by mutableStateOf(Screen.HOME)
        private set

    var controller by mutableStateOf<GameController?>(null)
        private set

    /** An invite that was opened while another game was on the table. */
    var waitingInvite by mutableStateOf<String?>(null)
        private set

    init {
        store.load()?.let { begin(it.mode, it, it.invite, null) }
    }

    fun show(target: Screen) {
        screen = if (target == Screen.GAME && controller == null) Screen.HOME else target
    }

    fun createGame() = begin(Mode.HOST, null, null, null)

    fun passAndPlay() = begin(Mode.LOCAL, null, null, null)

    /**
     * Join the game an invite points at. [text] may be the whole invite
     * message, the link, or the bare code. Returns a sentence for the player
     * when it cannot be used, or null once the game has been started.
     */
    fun join(text: String): String? {
        val ticket = Invite.find(text)
            ?: return "That is not an invite. Copy the whole message your friend sent, then tap Paste invite."
        if (IrohTransport.hostIdOf(ticket) == identity.endpointId) {
            return "That is your own invite. Send it to the friend you want to play."
        }
        begin(Mode.GUEST, null, ticket, null)
        return null
    }

    fun leave() {
        controller?.close()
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
    }

    fun onStop() {
        visible = false
        controller?.background()
    }

    override fun onCleared() {
        controller?.close()
        controller = null
    }

    /** Debug builds only: start a match that plays itself, for the automatic checks. */
    fun runTest(mode: String, ticket: String?, script: TestScript) {
        if (!debuggable) return
        when (mode) {
            "host" -> begin(Mode.HOST, null, null, script)
            "local" -> begin(Mode.LOCAL, null, null, script)
            "join" -> Invite.find(ticket)?.let { begin(Mode.GUEST, null, it, script) }
            "resume" -> store.load()?.let { begin(it.mode, it, it.invite, script) }
        }
    }

    private fun begin(mode: Mode, resumed: SavedMatch?, invite: String?, test: TestScript?) {
        controller?.close()
        if (resumed == null) store.clear()
        val next = GameController(getApplication(), mode, store, identity.secretKey, resumed, invite, test, report = debuggable)
        controller = next
        screen = Screen.GAME
        if (visible) next.foreground()
    }
}
