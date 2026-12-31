package app.carrom.p2p.game

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.setValue
import app.carrom.p2p.audio.Haptics
import app.carrom.p2p.audio.Sfx
import app.carrom.p2p.audio.Sound
import app.carrom.p2p.data.MatchStore
import app.carrom.p2p.data.Mode
import app.carrom.p2p.data.SavedMatch
import app.carrom.p2p.data.Sayings
import app.carrom.p2p.data.Senses
import carrom.core.match.Bot
import carrom.core.match.MatchSession
import carrom.core.match.Rng
import carrom.core.match.ShotInput
import carrom.core.net.Msg
import carrom.core.net.Protocol
import carrom.core.net.Refusal
import carrom.core.rules.GameState
import carrom.core.rules.QueenEvent
import carrom.core.rules.Rules
import carrom.core.rules.SEAT_GUEST
import carrom.core.rules.SEAT_HOST
import carrom.core.rules.ShotSummary
import carrom.core.sim.BLACK
import carrom.core.sim.MAX_SHOT_SPEED
import carrom.core.sim.MIN_SHOT_SPEED
import carrom.core.sim.NOBODY
import carrom.core.sim.POCKET_CENTRE
import carrom.core.sim.STEPS_PER_SECOND
import carrom.core.sim.STRIKER
import carrom.core.sim.World
import carrom.core.sim.baselineY
import carrom.core.sim.ownerOf
import carrom.net.IrohTransport
import carrom.net.Link
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * The program takes this device's turns, for the automatic two-device check:
 * until board [stopBoard] has had [stopTurn] shots, asking for the next board
 * along the way if [rematch] is set.
 */
class TestScript(val stopBoard: Int, val stopTurn: Int, seed: Long, val rematch: Boolean) {
    val rng = Rng(seed)
}

/**
 * Everything one match needs on this device: the session, its connection,
 * storage, sound, and the striker the player is lining up. The screen reads
 * from here and calls back into it; nothing here draws.
 *
 * Main thread only.
 */
class GameController(
    context: Context,
    val mode: Mode,
    /** Where the match is kept between runs of the app, or null for a table that is only there to be watched. */
    private val store: MatchStore?,
    secretKey: ByteArray,
    resumed: SavedMatch?,
    private val invite: String?,
    /** What the player calls themselves, for the other player to see. */
    name: String = "",
    private val test: TestScript? = null,
    /** Write turn numbers and board hashes to the log, for the automatic checks. */
    private val report: Boolean = false,
    /** A connection made up for looking at the screens, in place of a real one. */
    link: Link? = null,
    /** What the player wants to hear and feel. Without it the table is silent and still. */
    val senses: Senses? = null,
    sayings: Sayings? = null,
) : MatchSession.Listener, World.Events {

    private val app = context.applicationContext
    private val sfx = senses?.let { Sfx(app) { it.sounds } }
    private val haptics = senses?.let { Haptics(app) { it.touch } }

    val transport: Link? = link ?: when (mode) {
        Mode.LOCAL -> null
        Mode.HOST -> IrohTransport(
            IrohTransport.Config(
                secretKey,
                IrohTransport.Role.HOST,
                seat = resumed?.peer,
                seatTaken = Protocol.encode(Msg.Refused(Refusal.FULL)),
            ),
            app.mainExecutor,
        ) { Log.d(TAG, it) }
        Mode.GUEST -> IrohTransport(
            IrohTransport.Config(secretKey, IrohTransport.Role.JOIN, invite = invite),
            app.mainExecutor,
        ) { Log.d(TAG, it) }
    }

    val session = MatchSession(
        localSeat = when (mode) {
            Mode.LOCAL -> null
            Mode.HOST -> SEAT_HOST
            Mode.GUEST -> SEAT_GUEST
        },
        isHost = mode != Mode.GUEST,
        initial = resumed?.state ?: when (mode) {
            // A guest learns which match it is in from the host's first message.
            Mode.GUEST -> Rules.newMatch(0L)
            else -> Rules.newMatch(Random.nextLong(1, Long.MAX_VALUE))
        },
        transport = transport,
        localName = name,
        peerName = resumed?.peerName.orEmpty(),
        peerLeft = resumed?.left ?: false,
    )

    /** What the two players say to each other, or null when they share one phone. */
    val talking: Talking? = if (mode == Mode.LOCAL) null else Talking(app, session, senses, sayings, sfx, report)

    /** Whether a player new to the buttons may be shown how they work. A script knows already. */
    val teaches: Boolean get() = test == null

    /** Changes every frame something on the board needs redrawing. */
    var tick by mutableLongStateOf(0L)
        private set

    /** Changes whenever the text around the board may need to. */
    var revision by mutableIntStateOf(0)
        private set

    // The local player's aim, in board centimetres. The striker's place is
    // state, so the slider that shows it follows without being told.
    var strikerX by mutableDoubleStateOf(0.0)
        private set
    var pulling = false
        private set
    var pullX = 0.0
        private set
    var pullY = 0.0
        private set

    /** True once the other player has been connected at least once. */
    var everConnected = resumed?.state?.let { it.turn > 0 || it.board > 1 } ?: false
        private set

    /** Trying to connect for long enough that the player should be told why. */
    var stalled = false
        private set

    /** Host: somebody called with a different version of the game since the last caller who could play. */
    var otherVersionCalled = false
        private set

    /** What is moving on the table apart from the shot itself. */
    val scene = Scene(moving = Settings.Global.getFloat(app.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) != 0f)

    /** The time the scene runs on: nanoseconds of drawn frames. */
    val clock: Long get() = clockNanos

    /** Pixels to a centimetre on the board as it is drawn now, told by the board for whoever lays things out beside it. */
    var boardScale by mutableFloatStateOf(0f)

    private var clockNanos = 0L
    private var sceneBusy = false
    private var saidAt = -1L
    private var shotFrom: GameState? = null
    private var strikerRestX = 0.0
    private var strikerRestY = 0.0
    private var sceneBoard = 0
    private var carryNanos = 0L
    private var offlineNanos = 0L
    private var sinceAimSentNanos = 0L
    private var aimDirty = false
    private var sinceSettledNanos = 0L
    private var saved: String? = null
    private var loggedHash = 0L
    private var loggedSynced = false
    private var loggedEvents = ""
    private var loggedTicket: String? = null
    private var loggedStatus: String? = null
    private var foreground = false
    private var closed = false

    private val connectivity = app.getSystemService(ConnectivityManager::class.java)
    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            transport?.networkChanged()
        }

        override fun onLost(network: Network) {
            transport?.networkChanged()
        }
    }

    init {
        session.listener = this
        session.simEvents = this
        placeStriker()
        save()
    }

    /**
     * The person at the bottom of the screen: the local player, or the first
     * player when two share one phone. Colours swap between boards, so the
     * view is turned whenever this seat is playing black.
     */
    val bottomSeat: Int get() = session.localSeat ?: SEAT_HOST

    val flipped: Boolean get() = session.state.colourOf(bottomSeat) == BLACK

    /** True while the other player has never joined: show the invite. */
    val inLobby: Boolean get() = mode == Mode.HOST && !everConnected

    /** Host: nobody holds the other seat, so whoever comes with the invite takes it. */
    val seatFree: Boolean get() = mode == Mode.HOST && transport?.seat?.value == null

    /** Joiner: nobody is going to answer, so there is no use in dialling. */
    private val givenUp: Boolean get() = mode == Mode.GUEST && (session.refused || session.peerLeft)

    /** The invite to send, once the host has one. */
    val ticket: String? get() = transport?.ticket?.value

    fun foreground() {
        if (closed || foreground) return
        foreground = true
        talking?.shown()
        handler.removeCallbacks(letGo)
        // Asleep for longer than the grace period: the timer that should have
        // let go never ran, and the connection has gone stale. Start clean.
        val away = SystemClock.elapsedRealtime() - leftAt
        if (online && leftAt != 0L && away > GRACE_MS) letGo.run()
        if (!givenUp) goOnline()
        offlineNanos = 0L
        stalled = false
        revision++
    }

    private fun goOnline() {
        if (transport == null || online) return
        online = true
        transport.connect()
        try {
            connectivity?.registerDefaultNetworkCallback(networkCallback)
        } catch (_: RuntimeException) {
            // Too many callbacks registered; iroh still notices most changes itself.
        }
    }

    /**
     * The app left the screen. Android stops serving an app's sockets once it
     * has been in the background for a while, so the connection is closed
     * properly and reopened on return. A glance at another app is not worth
     * that: reconnecting costs several seconds, so for a short while the
     * connection is simply left open.
     */
    fun background() {
        if (!foreground) return
        foreground = false
        pulling = false
        talking?.hidden()
        leftAt = SystemClock.elapsedRealtime()
        if (online) handler.postDelayed(letGo, GRACE_MS)
    }

    private val handler = Handler(Looper.getMainLooper())
    private var online = false
    private var leftAt = 0L

    private val letGo = Runnable {
        if (!online) return@Runnable
        online = false
        transport?.pause()
        try {
            connectivity?.unregisterNetworkCallback(networkCallback)
        } catch (_: RuntimeException) {
            // Was never registered.
        }
    }

    /** Start connecting again after the player asked to. */
    fun retry() {
        offlineNanos = 0L
        stalled = false
        if (session.refused) session.askAgain()
        if (foreground) goOnline()
        if (online) transport?.connect()
        revision++
    }

    /** Host: the other player is not coming back, and whoever has the invite may take their place. */
    fun freeSeat() {
        transport?.freeSeat()
        session.forgetPeer()
    }

    /** Leave the game for good, telling the other player if they can be reached. */
    fun leave() {
        if (!closed) session.leave()
        close()
    }

    /** Let go of everything. Says nothing to the other player, who will take this device to be away. */
    fun close() {
        if (closed) return
        foreground = false
        closed = true
        // A message still on its way in must not bring back a game that has been left.
        session.listener = null
        session.simEvents = null
        talking?.close()
        handler.removeCallbacks(letGo)
        if (online) {
            online = false
            try {
                connectivity?.unregisterNetworkCallback(networkCallback)
            } catch (_: RuntimeException) {
                // Was never registered.
            }
        }
        // Not paused first: closing sends what is queued, and pausing would drop it.
        transport?.close()
        sfx?.release()
    }

    /** Everything on the table stands still, so that a shot can be looked at part way. */
    var frozen = false

    /** Something on the table is still moving: the shot, or what follows it. */
    val busy: Boolean get() = session.isRolling || sceneBusy || scene.flights.isNotEmpty() || scene.strikerLeft() != null

    /** Called once per drawn frame with the time since the last one. */
    fun onFrame(elapsedNanos: Long) {
        sfx?.newFrame()
        if (frozen) return
        val elapsed = elapsedNanos.coerceIn(0L, MAX_FRAME_NANOS)
        clockNanos += elapsed
        talking?.onFrame(elapsed)
        val busy = scene.step(clockNanos)
        // Once more after the last arrival, to draw things where they came to rest.
        if (busy || sceneBusy) tick++
        sceneBusy = busy

        if (session.isRolling) {
            carryNanos += elapsed
            val steps = (carryNanos * STEPS_PER_SECOND / NANOS_PER_SECOND).toInt()
            carryNanos -= steps * NANOS_PER_SECOND / STEPS_PER_SECOND
            // If the opponent has already shot again, run this replay fast to catch up.
            session.advance(if (session.isBehind) steps * CATCH_UP_SPEED else steps)
            session.world?.let {
                if (it.live[STRIKER]) {
                    strikerRestX = it.x[STRIKER]
                    strikerRestY = it.y[STRIKER]
                }
            }
            tick++
        } else {
            carryNanos = 0L
            sinceSettledNanos += elapsed
        }

        // Let the opponent watch the shot being lined up.
        sinceAimSentNanos += elapsed
        if (aimDirty && sinceAimSentNanos >= AIM_INTERVAL_NANOS) {
            val shot = pendingShot()
            session.aim(strikerX, shot?.vx ?: 0.0, shot?.vy ?: 0.0, pulling)
            aimDirty = false
            sinceAimSentNanos = 0L
        }
        if (session.remoteAim != null) tick++

        if (transport != null && !session.connected) {
            offlineNanos += elapsed
            if (!stalled && offlineNanos > STALLED_AFTER_NANOS) {
                stalled = true
                revision++
            }
        }

        reportForTests()
        autoplay()
    }

    /**
     * True when the striker slider on the near side of the board should
     * answer to a finger, or with [far] the one on the far side, which only
     * exists when two people share the phone.
     */
    fun canPlace(far: Boolean): Boolean {
        if (!session.canShoot()) return false
        val state = session.state
        val moverIsNear = state.colourOf(bottomSeat) == state.toMove
        return moverIsNear != far
    }

    /** Slide the striker along the baseline towards [x], stopping clear of any coin. */
    fun moveStriker(x: Double) {
        if (!session.canShoot()) return
        strikerX = Rules.nearestStrikerSpot(session.state, session.state.toMove, x)
        aimDirty = true
        tick++
    }

    /** The finger is pulled back from the striker by this much, in board centimetres. */
    fun pull(dx: Double, dy: Double) {
        if (!session.canShoot()) return
        pulling = true
        pullX = dx
        pullY = dy
        aimDirty = true
        tick++
    }

    fun cancelPull() {
        if (!pulling) return
        pulling = false
        aimDirty = true
        tick++
    }

    /** Let go. Shoots if the pull makes a legal shot, otherwise just relaxes. */
    fun release() {
        val shot = pendingShot()
        pulling = false
        tick++
        if (shot == null) {
            aimDirty = true
            return
        }
        if (session.shoot(shot.strikerX, shot.vx, shot.vy)) {
            val power = (sqrt(shot.vx * shot.vx + shot.vy * shot.vy) / MAX_SHOT_SPEED).toFloat()
            sfx?.flick(power)
            haptics?.flick(power)
            if (report) Log.i(TEST_TAG, "shot x=${shot.strikerX} vx=${shot.vx} vy=${shot.vy}")
        }
    }

    /** How much of a full pull the finger has drawn, from nought to one. */
    val pullFraction: Double
        get() {
            if (!pulling) return 0.0
            val length = sqrt(pullX * pullX + pullY * pullY)
            return ((length - MIN_PULL_CM) / (MAX_PULL_CM - MIN_PULL_CM)).coerceIn(0.0, 1.0)
        }

    /**
     * The shot a release would make right now, or null if the pull is too
     * short or points the wrong way. Pull length sets the speed; the striker
     * leaves in the direction opposite the pull.
     *
     * Speed does not rise evenly with the pull. The first part of the travel
     * adds it slowly, so a soft shot has room to be judged, and the last part
     * adds it quickly.
     */
    fun pendingShot(): ShotInput? {
        if (!pulling || !session.canShoot()) return null
        return shotFor(session.state, strikerX, pullX, pullY)
    }

    fun requestRematch() {
        session.requestRematch()
    }

    override fun onShotStarted(shooter: Int) {
        shotFrom = session.state
        strikerRestX = strikerX
        strikerRestY = baselineY(shooter)
        pulling = false
        carryNanos = 0L
        tick++
        revision++
    }

    override fun onShotSettled(summary: ShotSummary) {
        sinceSettledNanos = 0L
        shotFrom?.let { scene.settled(it, session.state, strikerRestX, strikerRestY, clockNanos) }
        shotFrom = null
        sceneBoard = session.state.board
        // What the shot came to is said once, by the thing that matters most.
        val mine = isMine(summary.shooter)
        val won = summary.winner != NOBODY && isMine(summary.winner)
        if (summary.winner != NOBODY || summary.foul || summary.queen == QueenEvent.COVERED || summary.queen == QueenEvent.POCKETED) saidAt = clockNanos
        when {
            summary.winner != NOBODY -> {
                sfx?.play(if (won) Sound.WON else Sound.LOST)
                if (won) haptics?.won()
            }
            summary.foul -> {
                sfx?.play(Sound.FOUL)
                if (mine) haptics?.foul()
            }
            summary.queen == QueenEvent.COVERED -> sfx?.play(Sound.COVER)
            summary.queen == QueenEvent.POCKETED -> sfx?.play(Sound.QUEEN)
        }
    }

    /** Whether [colour] is played by someone holding this phone. */
    private fun isMine(colour: Int): Boolean = session.localSeat.let { it == null || session.state.colourOf(it) == colour }

    override fun onPeerSeated() {
        transport?.giveSeat()
        otherVersionCalled = false
    }

    override fun onChanged() {
        if (session.connected && session.synced && !everConnected) everConnected = true
        if (session.versionMismatch && mode == Mode.HOST) otherVersionCalled = true
        if (session.connected) {
            offlineNanos = 0L
            stalled = false
        }
        if (givenUp) letGo.run()
        // A new board, or one put right from the other phone, has nothing in the air.
        if (session.state.board != sceneBoard) {
            sceneBoard = session.state.board
            scene.clear()
        }
        val wasMyTurn = myTurn
        placeStriker()
        // The turn coming to you is told, unless what the shot came to has just been.
        if (myTurn && !wasMyTurn && mode != Mode.LOCAL && everConnected && session.state.turn > 0) {
            if (saidAt != clockNanos) sfx?.play(Sound.TURN)
            haptics?.turn()
        }
        save()
        reportState()
        tick++
        revision++
    }

    private var myTurn = false
    private var placedForBoard = 0
    private var placedForTurn = -1

    /** A new turn starts with the striker in the middle of the line; within a turn it stays where it was put. */
    private fun placeStriker() {
        myTurn = session.isLocalTurn()
        if (!myTurn) return
        val state = session.state
        val fresh = state.board != placedForBoard || state.turn != placedForTurn
        placedForBoard = state.board
        placedForTurn = state.turn
        strikerX = Rules.nearestStrikerSpot(state, state.toMove, if (fresh) 0.0 else strikerX)
    }

    private fun save() {
        val state = session.state
        // A guest has nothing worth keeping until the host has told it the match.
        if (closed || (mode == Mode.GUEST && state.matchId == 0L)) return
        val peer = if (mode == Mode.HOST) transport?.seat?.value else null
        val now = "${state.hash()} $peer ${session.peerLeft} ${session.peerName}"
        if (now == saved) return
        saved = now
        store?.save(SavedMatch(mode, state, invite, peer, session.peerName, session.peerLeft))
    }

    override fun onBodiesHit(speed: Double, strikerInvolved: Boolean) {
        sfx?.bodiesHit(speed, strikerInvolved)
    }

    override fun onCushionHit(speed: Double) {
        sfx?.cushionHit(speed)
    }

    override fun onPocketed(body: Int) {
        sfx?.pocketed()
        // A coin of your own going down is felt as well as seen.
        val shooter = session.shooter
        if (body != STRIKER && shooter != NOBODY && ownerOf(body) == shooter && isMine(shooter)) haptics?.ownCoin()
        val world = session.world ?: return
        // It goes down the pocket in the corner it reached.
        val x = if (world.x[body] < 0.0) -POCKET_CENTRE else POCKET_CENTRE
        val y = if (world.y[body] < 0.0) -POCKET_CENTRE else POCKET_CENTRE
        scene.sank(body, world.x[body], world.y[body], x, y, clockNanos)
    }

    // Everything below serves the automatic two-device check and is inert in
    // normal play: it only acts when the app was started with a test script.

    private fun reportForTests() {
        if (!report) return
        val ticket = transport?.ticket?.value
        if (ticket != null && ticket != loggedTicket) {
            loggedTicket = ticket
            Log.i(TEST_TAG, "ticket=$ticket")
        }
        val status = transport?.status?.value?.toString()
        if (status != loggedStatus) {
            loggedStatus = status
            Log.i(TEST_TAG, "status=$status")
        }
        reportState()
    }

    /** Called on every change, so no settled board is missed however fast the next shot follows. */
    private fun reportState() {
        if (!report) return
        val events = "left=${session.peerLeft} refused=${session.refused} mismatch=${session.versionMismatch} " +
            "seat=${if (mode == Mode.HOST) !seatFree else null} name=${session.peerName}"
        if (events != loggedEvents) {
            loggedEvents = events
            Log.i(TEST_TAG, "peer $events")
        }
        val synced = session.connected && session.synced
        if (session.isRolling || !synced) {
            if (!synced) loggedSynced = false
            return
        }
        val state = session.state
        val hash = state.hash()
        if (!loggedSynced) {
            // Said again after every reconnect, so a check can see both sides agree.
            loggedSynced = true
            Log.i(TEST_TAG, "synced board=${state.board} turn=${state.turn} hash=$hash")
        }
        if (hash != loggedHash) {
            loggedHash = hash
            Log.i(
                TEST_TAG,
                "state board=${state.board} turn=${state.turn} hash=$hash desyncs=${session.desyncs} " +
                    "rejected=${session.rejectedShots} over=${state.isOver}",
            )
        }
    }

    private fun autoplay() {
        val script = test ?: return
        val state = session.state
        if (state.isOver) {
            val ready = session.connected && session.synced && !session.localWantsRematch
            if (script.rematch && state.board < script.stopBoard && ready) session.requestRematch()
            return
        }
        val wanted = state.board < script.stopBoard || (state.board == script.stopBoard && state.turn < script.stopTurn)
        if (!wanted || !session.canShoot() || sinceSettledNanos < AUTOPLAY_PAUSE_NANOS) return
        val shot = Bot.bestShot(state, script.rng, tries = 6)
        session.shoot(shot.strikerX, shot.vx, shot.vy)
    }

    companion object {
        private const val TAG = "Carrom"
        const val TEST_TAG = "CARROM_TEST"

        /**
         * Pulling back this far gives full power. A long pull is a long lever:
         * the same wobble of the finger turns the shot less.
         */
        const val MAX_PULL_CM = 24.0

        /** A pull shorter than this is a change of mind, not a shot. */
        const val MIN_PULL_CM = 1.6

        /** The share of full power the pull would give at its start if speed rose evenly. */
        private const val SOFT_START = 0.45

        private const val NANOS_PER_SECOND = 1_000_000_000L

        // After a stall, catch up gradually instead of jumping.
        private const val MAX_FRAME_NANOS = 50_000_000L
        private const val AIM_INTERVAL_NANOS = 66_000_000L
        private const val STALLED_AFTER_NANOS = 30L * NANOS_PER_SECOND
        private const val AUTOPLAY_PAUSE_NANOS = 400_000_000L
        private const val CATCH_UP_SPEED = 4

        /** How long the connection is left open after the app leaves the screen. */
        const val GRACE_MS = 15_000L

        /**
         * The shot that letting go makes with the striker at [strikerX] and the
         * finger pulled back by ([pullX], [pullY]) centimetres, or null if the
         * pull is too short or points the wrong way.
         */
        fun shotFor(state: GameState, strikerX: Double, pullX: Double, pullY: Double): ShotInput? {
            val length = sqrt(pullX * pullX + pullY * pullY)
            if (length < MIN_PULL_CM) return null
            val t = ((length - MIN_PULL_CM) / (MAX_PULL_CM - MIN_PULL_CM)).coerceIn(0.0, 1.0)
            val power = t * (SOFT_START + (1.0 - SOFT_START) * t)
            val speed = MIN_SHOT_SPEED + (MAX_SHOT_SPEED - MIN_SHOT_SPEED) * power
            val vx = -pullX / length * speed
            val vy = -pullY / length * speed
            return if (Rules.isLegalShot(state, state.toMove, strikerX, vx, vy)) ShotInput(strikerX, vx, vy) else null
        }
    }
}
