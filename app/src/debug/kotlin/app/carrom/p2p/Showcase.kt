package app.carrom.p2p

import android.content.Context
import android.os.Handler
import android.os.Looper
import app.carrom.p2p.data.MatchStore
import app.carrom.p2p.data.Mode
import app.carrom.p2p.data.Release
import app.carrom.p2p.data.SavedMatch
import app.carrom.p2p.data.Sayings
import app.carrom.p2p.data.Senses
import app.carrom.p2p.data.Update
import app.carrom.p2p.game.GameController
import app.carrom.p2p.game.Lesson
import carrom.core.match.Bot
import carrom.core.match.MatchSession
import carrom.core.match.Rng
import carrom.core.net.Caps
import carrom.core.net.Emoji
import carrom.core.net.MemoryLink
import carrom.core.net.Msg
import carrom.core.net.Protocol
import carrom.core.net.Refusal
import carrom.core.net.Transport
import carrom.core.rules.GameState
import carrom.core.rules.QUEEN_COVERED
import carrom.core.rules.QUEEN_PENDING
import carrom.core.rules.Rules
import carrom.core.rules.SEAT_GUEST
import carrom.core.rules.SEAT_HOST
import carrom.core.sim.BASELINE_HALF_LENGTH
import carrom.core.sim.BLACK
import carrom.core.sim.COIN_COUNT
import carrom.core.sim.MAX_SHOT_SPEED
import carrom.core.sim.POCKET_CENTRE
import carrom.core.sim.QUEEN
import carrom.core.sim.SIM_VERSION
import carrom.core.sim.WHITE
import carrom.core.sim.ownerOf
import carrom.net.IrohTransport.Status
import carrom.net.Link
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Tables stopped at a chosen moment, so that every state of every screen can
 * be photographed and compared. The other player is a real session in this
 * same process, joined by a pretend network.
 *
 *     adb shell am start -n app.carrom.p2p/.MainActivity --es show NAME
 *
 * See scripts/look.sh for the names.
 */
object Showcase {
    private const val MATCH = 20261226L
    private val release = Release("0.9.0", "", 12_651_530, "")
    private val handler = Handler(Looper.getMainLooper())

    // Whatever keeps the pretend table going.
    private var wire: MemoryLink? = null
    private var line: Pretend? = null
    private var friend: MatchSession? = null
    private val pump = object : Runnable {
        override fun run() {
            val link = wire ?: return
            friend?.advance(400)
            link.pump()
            line?.tell(link.a.isConnected)
            handler.postDelayed(this, 50)
        }
    }

    fun open(model: AppViewModel, context: Context, name: String): Boolean {
        handler.removeCallbacksAndMessages(null)
        wire = null
        line = null
        friend = null
        model.updater.showForTest(null)
        when (name) {
            "home" -> model.present(null, Screen.HOME)
            "update" -> model.present(null, Screen.HOME).also { model.updater.showForTest(Update.Offered(release)) }
            "updating" -> model.present(null, Screen.HOME).also { model.updater.showForTest(Update.Coming(release, 42)) }
            "updatefail" -> model.present(null, Screen.HOME).also {
                model.updater.showForTest(Update.Failed(release, "The download stopped part way. Check the connection and try again."))
            }
            "name" -> model.present(null, Screen.HOME).also { model.changeName() }
            "join" -> model.present(null, Screen.JOIN)
            "howto" -> model.present(null, Screen.HOW_TO_PLAY)
            "learn1", "learn2", "learn3", "learn4" -> model.present(null, Screen.HOW_TO_PLAY, Lesson.entries[name.last() - '1'])
            "settings" -> model.present(null, Screen.SETTINGS)
            else -> model.present(table(context.applicationContext, name) ?: return false, Screen.GAME)
        }
        return true
    }

    private fun table(context: Context, name: String): GameController? = when (name) {
        "pass" -> local(context, mid().also { it.toMove = WHITE })
        "passfar" -> local(context, mid().also { it.toMove = BLACK })
        "lobby" -> online(context, null, connect = false)
        "lobbyother" -> online(context, null, theirVersion = SIM_VERSION + 1)
        "break" -> online(context, Rules.newMatch(MATCH))
        "mid" -> online(context, mid())
        "names" -> online(context, mid(), mine = "WWWWWWWWWWWW", theirs = "Maximilian J")
        "aim" -> online(context, mid()) { table, _ ->
            table.moveStriker(4.0)
            table.pull(3.4, -15.0)
        }
        "soft" -> online(context, mid()) { table, _ ->
            table.moveStriker(9.0)
            table.pull(-1.4, -4.2)
        }
        "roll" -> online(context, Rules.newMatch(MATCH)) { table, _ ->
            table.session.shoot(1.5, 0.0, MAX_SHOT_SPEED)
            later(430) { table.frozen = true }
        }
        "foul" -> online(context, Rules.newMatch(MATCH)) { table, _ ->
            // Straight down the side of the board into the far pocket.
            val dx = POCKET_CENTRE - BASELINE_HALF_LENGTH
            val dy = 2 * carrom.core.sim.BASELINE_Y + (POCKET_CENTRE - carrom.core.sim.BASELINE_Y)
            val k = MAX_SHOT_SPEED * 0.8 / kotlin.math.sqrt(dx * dx + dy * dy)
            table.session.shoot(Rules.nearestStrikerSpot(table.session.state, WHITE, BASELINE_HALF_LENGTH), dx * k, dy * k)
            // Not waited for: what is being looked at is how the board is left.
            later(900) { table.session.finishShot() }
        }
        "carry" -> online(context, mid()) { table, _ ->
            // One man on its way out of a pocket to the tray, another going back to the board.
            val now = table.session.state
            val before = now.copy()
            val out = whites.first { !now.pocketed[it] }
            val back = whites.last { now.pocketed[it] }
            before.pocketed[out] = true
            before.pocketed[back] = false
            table.scene.sank(back, 30.0, 31.0, POCKET_CENTRE, POCKET_CENTRE, table.clock)
            table.scene.settled(before, now, 10.0, 6.0, table.clock)
            later(430) { table.frozen = true }
        }
        "queen" -> online(context, mid().also {
            it.pocketed[QUEEN] = true
            it.queen = QUEEN_PENDING
            it.queenOwner = WHITE
        })
        "words" -> online(context, mid()) { table, other ->
            table.talking?.say("Arre yaar!")
            other.talk.say("Queen meri hai, dekhna. One more shot like that and this board is finished.")
        }
        "faces" -> online(context, mid()) { table, other ->
            table.talking?.react(Emoji.OLD[2])
            other.talk.react("\uD83D\uDD25")
        }
        "note" -> online(context, mid()) { _, other -> other.talk.speak(silence(6)) }
        "chat" -> online(context, mid()) { table, other -> converse(table, other) }
        "chatempty" -> online(context, mid().also { it.toMove = BLACK }) { table, _ -> table.talking?.openChat(true) }
        "chatover" -> online(context, over(BLACK)) { table, other ->
            converse(table, other)
            other.requestRematch()
        }
        "chatface" -> online(context, mid()) { table, other ->
            table.talking?.openChat(true)
            table.talking?.react(Emoji.OLD[2])
            other.talk.react("\uD83D\uDD25")
        }
        // Back after the app was closed: the friend's phone still has what was said.
        "recalled" -> online(context, mid(), before = listOf<(MatchSession, MatchSession) -> Unit>(
            { _, other -> other.talk.say("Ek aur board?") },
            { me, _ -> me.talk.say("Haan, chalo") },
            { _, other -> other.talk.speak(silence(6)) },
            { me, _ -> me.talk.say("Kya shot tha!") },
        )) { table, _ -> table.talking?.openChat(true) }
        "teach" -> online(context, mid().also { it.toMove = BLACK }, teach = 0)
        "teachlines" -> online(context, mid().also { it.toMove = BLACK }, teach = 1)
        "record" -> online(context, mid()) { table, _ -> table.talking?.recordForTest(12_000) }
        "older" -> online(context, mid(), theirCaps = Caps.NONE) { table, _ -> table.talking?.say("Hello?") }
        "theirs" -> online(context, mid().also { it.toMove = BLACK }) { _, other -> other.aim(6.0, 38.0, -120.0, true) }
        "away" -> online(context, mid().also { it.toMove = BLACK }, connect = false)
        "left" -> online(context, mid()) { _, other -> other.leave() }
        "free" -> online(context, mid(), connect = false, seat = null)
        "won" -> online(context, over(WHITE))
        "lost" -> online(context, over(BLACK))
        "again" -> online(context, over(BLACK)) { _, other -> other.requestRematch() }
        "differ" -> online(context, null, mode = Mode.GUEST, theirVersion = SIM_VERSION + 1)
        "joining" -> online(context, null, mode = Mode.GUEST, connect = false)
        "full" -> online(context, null, mode = Mode.GUEST, refuse = Refusal.FULL)
        "ended" -> online(context, null, mode = Mode.GUEST, refuse = Refusal.ENDED)
        else -> null
    }

    private fun converse(table: GameController, other: MatchSession) {
        val mine = table.talking ?: return
        mine.openChat(true)
        // One after another, so that they are heard in the order they were said.
        val said = listOf<() -> Unit>(
            { other.talk.say("Ek aur board?") },
            { mine.say("Haan, chalo") },
            { other.talk.speak(silence(6)) },
            { mine.say("Kya shot tha!") },
            { mine.say("I was sure the striker would follow it into the pocket") },
            { other.talk.say("Shabash!") },
        )
        said.forEachIndexed { i, what -> later(150L * i, what) }
    }

    /** So many seconds of nothing, in the frames a recorder writes. */
    private fun silence(seconds: Int): ByteArray {
        val frame = intArrayOf(0xff, 0xf1, 0x60, 0x40, 0x01, 0x7f, 0xfc, 0x01, 0x18, 0x20, 0x07)
        return ByteArray(frame.size * (seconds * 1000 / 64)) { frame[it % frame.size].toByte() }
    }

    private val whites = (0 until COIN_COUNT).filter { it != QUEEN && ownerOf(it) == WHITE }
    private val blacks = (0 until COIN_COUNT).filter { it != QUEEN && ownerOf(it) == BLACK }

    /** A board some way into a game, as play would leave it: four white and two black down, white to shoot. */
    private fun mid(): GameState {
        val session = MatchSession(localSeat = null, isHost = true, initial = Rules.newMatch(MATCH), transport = null)
        val rng = Rng(11L)
        repeat(7) {
            val shot = Bot.bestShot(session.state, rng, tries = 4)
            session.shoot(shot.strikerX, shot.vx, shot.vy)
            while (session.isRolling) session.advance(100_000)
        }
        return session.state.copy().also { s ->
            fun down(bodies: List<Int>, wanted: Int) {
                var have = bodies.count { s.pocketed[it] }
                for (body in bodies) {
                    if (have == wanted) break
                    if (have < wanted && !s.pocketed[body]) { s.pocketed[body] = true; have++ }
                    if (have > wanted && s.pocketed[body]) { s.pocketed[body] = false; have-- }
                }
            }
            down(whites, 4)
            down(blacks, 2)
            if (s.pocketed[QUEEN]) {
                s.pocketed[QUEEN] = false
                s.x[QUEEN] = 3.0
                s.y[QUEEN] = 11.0
            }
            s.queen = carrom.core.rules.QUEEN_ON_BOARD
            s.queenOwner = carrom.core.sim.NOBODY
            s.due[0] = 0
            s.due[1] = 0
            s.toMove = WHITE
            s.points[SEAT_HOST] = 7
            s.points[SEAT_GUEST] = 4
            s.board = 3
        }
    }

    /** The end of a board that [winner] took with the queen. */
    private fun over(winner: Int): GameState = mid().also { s ->
        s.board = 1
        for (body in if (winner == WHITE) whites else blacks) s.pocketed[body] = true
        s.pocketed[QUEEN] = true
        s.queen = QUEEN_COVERED
        s.queenOwner = winner
        s.winner = winner
        s.lastPoints = s.onBoard(1 - winner) + 3
        s.points[s.seatOf(winner)] += s.lastPoints
    }

    /** Not the player's own, which stay as they are. */
    private fun senses(context: Context) = Senses(context, "showcase.senses").apply { chooseAloud(false) }

    private fun store(context: Context) = MatchStore(context, "showcase")

    private fun local(context: Context, state: GameState): GameController =
        GameController(context, Mode.LOCAL, store(context), ByteArray(32), SavedMatch(Mode.LOCAL, state, null, null), null, senses = senses(context))

    /**
     * A game with a friend on a pretend network. [state] is the board to take
     * up, or null for a game not yet begun. Once the two are talking, [then]
     * is handed this side's table and the friend's session.
     */
    private fun online(
        context: Context,
        state: GameState?,
        mode: Mode = Mode.HOST,
        connect: Boolean = true,
        theirVersion: Int = SIM_VERSION,
        theirCaps: Int = Caps.ALL,
        seat: String? = "friend",
        refuse: Refusal? = null,
        mine: String = "Asha",
        theirs: String = "Meera",
        /** How much of the buttons this player has been shown. */
        teach: Int = 2,
        /** What this side and the friend said before this side's app was closed. */
        before: List<(MatchSession, MatchSession) -> Unit> = emptyList(),
        then: (GameController, MatchSession) -> Unit = { _, _ -> },
    ): GameController {
        val link = MemoryLink()
        val host = mode == Mode.HOST
        val pretend = Pretend(link.a, host, if (state != null && host) seat else null)
        val saved = state?.let { SavedMatch(mode, it, "showcase", if (host) seat else null, theirs) }
        if (refuse != null) {
            // Somebody who answers only to say no.
            link.b.listener = object : Transport.Listener {
                override fun onConnected() = link.b.send(Protocol.encode(Msg.Refused(refuse)))
                override fun onMessage(frame: ByteArray) = Unit
                override fun onDisconnected() = Unit
            }
        } else {
            friend = MatchSession(
                localSeat = if (host) SEAT_GUEST else SEAT_HOST,
                isHost = !host,
                initial = if (host) Rules.newMatch(0L) else Rules.newMatch(MATCH),
                transport = link.b,
                simVersion = theirVersion,
                localName = theirs,
                caps = theirCaps,
            )
        }
        if (before.isNotEmpty() && state != null) friend?.let { other ->
            val me = MatchSession(if (host) SEAT_HOST else SEAT_GUEST, host, state.copy(), link.a)
            link.a.connect()
            link.b.connect()
            link.pump()
            for (what in before) {
                what(me, other)
                link.pump()
            }
            link.drop()
            link.a.close()
            link.b.close()
        }
        val table = GameController(context, mode, store(context), ByteArray(32), saved, "showcase", name = mine, link = pretend,
            senses = senses(context), sayings = Sayings(context, "showcase.sayings").apply { teachFrom(teach) })
        wire = link
        line = pretend
        if (connect) link.b.connect()
        handler.post(pump)
        if (connect) later(350) { friend?.let { then(table, it) } }
        return table
    }

    private fun later(ms: Long, what: () -> Unit) = handler.postDelayed(what, ms)

    /** A connection that goes nowhere but the other end of a [MemoryLink]. */
    private class Pretend(private val end: Transport, private val host: Boolean, held: String?) : Link, Transport by end {
        override val status = MutableStateFlow<Status>(Status.Idle)
        override val ticket = MutableStateFlow(if (host) "carromshowcase" + "a".repeat(108) else null)
        override val seat = MutableStateFlow(held)

        fun tell(up: Boolean) {
            status.value = when {
                up -> Status.Connected("friend", "direct 24ms")
                host -> Status.WaitingForPeer
                else -> Status.Dialing(2)
            }
        }

        override fun pause() = Unit
        override fun networkChanged() = Unit

        override fun giveSeat() {
            seat.value = "friend"
        }

        override fun freeSeat() {
            seat.value = null
            end.hangUp()
        }
    }
}
