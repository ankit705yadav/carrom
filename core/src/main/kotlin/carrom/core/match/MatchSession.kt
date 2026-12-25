package carrom.core.match

import carrom.core.net.Msg
import carrom.core.net.Protocol
import carrom.core.net.Transport
import carrom.core.net.toDto
import carrom.core.net.toState
import carrom.core.rules.GameState
import carrom.core.rules.Rules
import carrom.core.rules.ShotSummary
import carrom.core.sim.HALF_BOARD
import carrom.core.sim.MAX_SHOT_SPEED
import carrom.core.sim.NOBODY
import carrom.core.sim.SIM_VERSION
import carrom.core.sim.World

/**
 * One device's view of a match: the settled board, the shot in motion if
 * there is one, and the conversation with the other device.
 *
 * Only the shot crosses the network. The shooter simulates at once; the other
 * device checks the shot is legal, runs the same simulation, and compares its
 * board with the one the shooter reports. If they differ it takes the
 * shooter's board and counts a desync, so play continues and the slip is
 * visible.
 *
 * Not thread-safe. Call everything, including the transport callbacks, from
 * one thread.
 */
class MatchSession(
    /** The local player's seat, or null when both players share this device. */
    val localSeat: Int?,
    val isHost: Boolean,
    initial: GameState,
    private val transport: Transport?,
    /** Only ever different from [SIM_VERSION] in a test. */
    private val simVersion: Int = SIM_VERSION,
) : Transport.Listener {

    interface Listener {
        fun onShotStarted(shooter: Int) {}
        fun onShotSettled(summary: ShotSummary) {}

        /** The settled board or the connection changed: redraw and save. */
        fun onChanged() {}
    }

    /** Where the opponent is aiming, as last heard. Velocity is what a release would send. */
    class RemoteAim(val strikerX: Double, val vx: Double, val vy: Double, val pulling: Boolean)

    var listener: Listener? = null

    /** Hears collisions during a shot, for sound. */
    var simEvents: World.Events? = null

    /** The board as of the last settled shot. */
    var state: GameState = initial
        private set

    /** The shot in motion, or null between shots. */
    var world: World? = null
        private set

    /** The colour whose shot is rolling. */
    var shooter: Int = NOBODY
        private set

    val isRolling: Boolean get() = world != null

    var connected: Boolean = transport == null
        private set

    /** True once both sides have exchanged boards after connecting. */
    var synced: Boolean = transport == null
        private set

    /**
     * The other device runs a different version of the simulation. The same
     * shot would land differently on each, so nothing is played until the
     * versions match.
     */
    var versionMismatch: Boolean = false
        private set

    /** The opponent's shot has been replayed here and their board has not arrived yet. */
    var awaitingResult: Boolean = false
        private set

    /** Times this device's replay disagreed with the shooter's board. */
    var desyncs: Int = 0
        private set

    /** Shots from the opponent that were refused as illegal or out of turn. */
    var rejectedShots: Int = 0
        private set

    var remoteAim: RemoteAim? = null
        private set

    var localWantsRematch: Boolean = false
        private set

    var remoteWantsRematch: Boolean = false
        private set

    var lastSummary: ShotSummary? = null
        private set

    private val scratch = World()
    private var pendingResult: Msg.Result? = null

    // What the opponent sent while one of their shots was still replaying
    // here. A player who pockets a coin shoots again, and can do so before
    // this device has finished showing the shot before.
    private val backlog = ArrayDeque<Msg>()

    /** The opponent has already played on; whoever is animating the replay should hurry. */
    val isBehind: Boolean get() = backlog.isNotEmpty()

    private val replaying: Boolean
        get() = isRolling && localSeat != null && state.colourOf(localSeat) != shooter

    init {
        transport?.listener = this
    }

    /** The colour the local player holds on this board, or whoever is to move when sharing. */
    fun localColour(): Int = if (localSeat == null) state.toMove else state.colourOf(localSeat)

    fun isLocalTurn(): Boolean = !state.isOver && (localSeat == null || state.colourOf(localSeat) == state.toMove)

    fun canShoot(): Boolean = isLocalTurn() && !isRolling && !awaitingResult && connected && synced

    /** Release the striker. Returns false if the shot is not allowed right now. */
    fun shoot(strikerX: Double, vx: Double, vy: Double): Boolean {
        if (!canShoot()) return false
        val player = state.toMove
        if (!Rules.isLegalShot(state, player, strikerX, vx, vy)) return false
        send(Msg.Shot(state.board, state.turn, strikerX.toRawBits(), vx.toRawBits(), vy.toRawBits()))
        start(player, strikerX, vx, vy)
        return true
    }

    /** Tell the opponent where the striker is and how the shot is lined up. */
    fun aim(strikerX: Double, vx: Double, vy: Double, pulling: Boolean) {
        if (transport == null || !canShoot()) return
        send(Msg.Aim(state.board, state.turn, strikerX.toRawBits(), vx.toRawBits(), vy.toRawBits(), pulling))
    }

    /** Run the rolling shot forward by up to [steps]. Returns true while it is still rolling. */
    fun advance(steps: Int): Boolean {
        val w = world ?: return false
        var n = 0
        while (n < steps) {
            if (!w.step()) {
                settle()
                return false
            }
            n++
        }
        return true
    }

    /** Skip the rest of the animation and settle now. */
    fun finishShot() {
        val w = world ?: return
        w.runToRest()
        settle()
    }

    /** Ask for another board. With both players on one device it starts at once. */
    fun requestRematch() {
        if (!state.isOver) return
        if (transport == null) {
            startNextBoard()
            return
        }
        if (!localWantsRematch) {
            localWantsRematch = true
            send(Msg.Rematch(state.board))
        }
        if (remoteWantsRematch) startNextBoard() else listener?.onChanged()
    }

    private fun start(player: Int, strikerX: Double, vx: Double, vy: Double) {
        scratch.load(state.x, state.y, state.pocketed)
        scratch.launch(player, strikerX, vx, vy)
        scratch.events = simEvents
        world = scratch
        shooter = player
        remoteAim = null
        listener?.onShotStarted(player)
    }

    private fun settle() {
        val w = world ?: return
        val shotWasLocal = localSeat == null || state.colourOf(localSeat) == shooter
        val next = state.copy()
        val summary = Rules.resolve(next, w)
        world = null
        state = next
        lastSummary = summary
        if (transport != null) {
            if (shotWasLocal) {
                send(Msg.Result(next.toDto(), next.hash()))
            } else {
                val arrived = pendingResult
                pendingResult = null
                if (arrived != null) reconcile(arrived) else awaitingResult = true
            }
        }
        listener?.onShotSettled(summary)
        listener?.onChanged()
        drainBacklog()
    }

    /** Take up, in order, what arrived during the replay that has just settled. */
    private fun drainBacklog() {
        while (backlog.isNotEmpty()) {
            if (isRolling) {
                // The next shot is replaying. If its result is here too, hold it for the end.
                val next = backlog.first()
                if (next is Msg.Result && pendingResult == null) {
                    backlog.removeFirst()
                    pendingResult = next
                }
                return
            }
            handle(backlog.removeFirst())
        }
    }

    /** Compare the shooter's board with ours and take theirs if it differs or is ahead. */
    private fun reconcile(result: Msg.Result) {
        awaitingResult = false
        if (result.hash == state.hash()) return
        val theirs = result.state.toState() ?: return
        if (theirs.hash() != result.hash || theirs.matchId != state.matchId) return
        if (order(theirs, state) < 0) return
        state = theirs
        desyncs++
    }

    override fun onConnected() {
        connected = true
        synced = false
        versionMismatch = false
        // Boards are only compared between shots.
        backlog.clear()
        if (isRolling) finishShot()
        awaitingResult = false
        pendingResult = null
        send(Msg.Sync(state.toDto(), state.hash(), localWantsRematch, simVersion))
        listener?.onChanged()
    }

    override fun onDisconnected() {
        connected = false
        synced = false
        versionMismatch = false
        remoteAim = null
        // Whatever was queued is settled by the sync on reconnecting.
        backlog.clear()
        listener?.onChanged()
    }

    override fun onMessage(frame: ByteArray) {
        val msg = Protocol.decode(frame) ?: return
        if (replaying && (msg is Msg.Shot || msg is Msg.Result || msg is Msg.Rematch)) {
            // Judged when the replay settles, against the board it leaves.
            if (msg is Msg.Result && pendingResult == null && backlog.isEmpty()) {
                pendingResult = msg
            } else if (backlog.size < MAX_BACKLOG) {
                backlog.addLast(msg)
            } else {
                rejectedShots++
            }
            return
        }
        handle(msg)
    }

    private fun handle(msg: Msg) {
        when (msg) {
            is Msg.Sync -> onSync(msg)
            is Msg.Shot -> onShot(msg)
            is Msg.Result -> onResult(msg)
            is Msg.Aim -> onAim(msg)
            is Msg.Rematch -> onRematch(msg)
        }
    }

    private fun onSync(msg: Msg.Sync) {
        if (msg.v != simVersion) {
            versionMismatch = true
            synced = false
            listener?.onChanged()
            return
        }
        backlog.clear()
        if (isRolling) finishShot()
        val theirs = msg.state.toState()
        if (theirs == null || theirs.hash() != msg.hash) return

        val sameMatch = theirs.matchId == state.matchId
        val ahead = order(theirs, state)
        val take = when {
            // The host decides which match this is.
            !sameMatch -> !isHost
            ahead > 0 -> true
            ahead < 0 -> false
            // Same turn, different boards: the host's stands.
            theirs.hash() != state.hash() -> !isHost
            else -> false
        }
        if (take) {
            if (sameMatch && ahead == 0) desyncs++
            if (!sameMatch) {
                localWantsRematch = false
                lastSummary = null
            }
            state = theirs
        }
        awaitingResult = false
        pendingResult = null
        synced = true

        // Rematch requests refer to a finished board; drop any that no longer apply.
        if (!state.isOver) localWantsRematch = false
        remoteWantsRematch = msg.wantsRematch && msg.state.board == state.board && state.isOver
        if (state.isOver && localWantsRematch && remoteWantsRematch) {
            startNextBoard()
        } else {
            listener?.onChanged()
        }
    }

    private fun onShot(msg: Msg.Shot) {
        val player = state.toMove
        val strikerX = Double.fromBits(msg.x)
        val vx = Double.fromBits(msg.vx)
        val vy = Double.fromBits(msg.vy)
        val acceptable = synced && !isRolling && !isLocalTurn() &&
            msg.board == state.board && msg.turn == state.turn &&
            Rules.isLegalShot(state, player, strikerX, vx, vy)
        if (!acceptable) {
            rejectedShots++
            listener?.onChanged()
            return
        }
        awaitingResult = false
        start(player, strikerX, vx, vy)
    }

    private fun onResult(msg: Msg.Result) {
        if (!synced) return
        reconcile(msg)
        listener?.onChanged()
    }

    private fun onAim(msg: Msg.Aim) {
        if (!synced || isRolling || isLocalTurn()) return
        if (msg.board != state.board || msg.turn != state.turn) return
        val x = Double.fromBits(msg.x)
        val vx = Double.fromBits(msg.vx)
        val vy = Double.fromBits(msg.vy)
        // Only ever drawn, but a screen cannot draw at "not a number".
        if (!x.isFinite() || !vx.isFinite() || !vy.isFinite()) return
        val limit = MAX_SHOT_SPEED * 2
        if (x < -HALF_BOARD || x > HALF_BOARD || vx < -limit || vx > limit || vy < -limit || vy > limit) return
        remoteAim = RemoteAim(x, vx, vy, msg.pulling)
    }

    private fun onRematch(msg: Msg.Rematch) {
        if (!state.isOver || msg.board != state.board) return
        remoteWantsRematch = true
        if (localWantsRematch) startNextBoard() else listener?.onChanged()
    }

    private fun startNextBoard() {
        state = Rules.nextBoard(state)
        localWantsRematch = false
        remoteWantsRematch = false
        awaitingResult = false
        pendingResult = null
        backlog.clear()
        remoteAim = null
        lastSummary = null
        listener?.onChanged()
    }

    private fun send(msg: Msg) {
        transport?.send(Protocol.encode(msg))
    }

    private companion object {
        /** More queued messages than any honest opponent sends during one replay. */
        const val MAX_BACKLOG = 32

        /** Positive if [a] is further along than [b], negative if behind. */
        fun order(a: GameState, b: GameState): Int =
            if (a.board != b.board) a.board.compareTo(b.board) else a.turn.compareTo(b.turn)
    }
}
