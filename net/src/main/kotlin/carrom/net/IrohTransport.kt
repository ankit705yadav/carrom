package carrom.net

import carrom.core.net.Transport
import computer.iroh.BiStream
import computer.iroh.Connection
import computer.iroh.Endpoint
import computer.iroh.EndpointAddr
import computer.iroh.EndpointOptions
import computer.iroh.EndpointTicket
import computer.iroh.Incoming
import computer.iroh.SecretKey
import computer.iroh.presetN0
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.Executor

/**
 * [Transport] over iroh: a direct, encrypted QUIC connection between two
 * devices, found by public key, with n0's public relays as the fallback path.
 *
 * The host binds an endpoint and waits; its [ticket] is the invite. The joiner
 * dials the ticket and redials with backoff whenever the connection drops.
 *
 * The host has one seat to give. Until it is given, with [giveSeat], whoever
 * calls last is the one on the line. Once it is, only that device is let in
 * and anyone else is told the game is full.
 *
 * Runs on the JVM and on Android alike. On Android the app must call
 * `IrohAndroid.installAndroidContext` before the first [connect].
 */
class IrohTransport(
    private val config: Config,
    /** Where listener callbacks run, for example the main thread. Everything but [close] is called from there too. */
    private val callbacks: Executor,
    private val log: (String) -> Unit = {},
) : Link {

    enum class Role { HOST, JOIN }

    class Config(
        /** 32-byte iroh secret key. Reuse it so the endpoint ID stays stable. */
        val secretKey: ByteArray,
        val role: Role,
        /** The host's ticket. Required when joining. */
        val invite: String? = null,
        /** Host only: the endpoint ID that holds the other seat, when a game is taken up again. */
        val seat: String? = null,
        /** Host only: the message for a caller who finds the seat taken. */
        val seatTaken: ByteArray? = null,
    )

    sealed interface Status {
        /** Not running: before [connect], while paused, or after [close]. */
        data object Idle : Status
        data object Starting : Status

        /** Host is reachable and nobody is on the line. */
        data object WaitingForPeer : Status
        data class Dialing(val attempt: Int) : Status

        /** [path] says whether traffic is direct or relayed, for the connection details. */
        data class Connected(val peerId: String, val path: String) : Status

        /** Will not recover by retrying, for example the game is full. */
        data class Failed(val reason: String) : Status
    }

    private val _status = MutableStateFlow<Status>(Status.Idle)
    override val status: StateFlow<Status> = _status

    private val _ticket = MutableStateFlow<String?>(null)

    /** Host only: the invite to share, available once the endpoint is online. */
    override val ticket: StateFlow<String?> = _ticket

    private val _seat = MutableStateFlow(config.seat)

    /** Host only: the endpoint ID of the player who holds the other seat, or null while it is free. */
    override val seat: StateFlow<String?> = _seat

    override var listener: Transport.Listener? = null

    /** A line and who is at the other end of it. */
    private class Open(val line: Line, val peer: String, var job: Job? = null)

    /** The line in use, as the network side knows it. */
    @Volatile
    private var open: Open? = null

    /** The line the listener has been told about. Only touched where callbacks run. */
    private var told: Open? = null

    override val isConnected: Boolean get() = told != null

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    // One run at a time for this key, in the whole process: a new run waits
    // until the endpoint before it has shut down.
    private val runLock = lockFor(config.secretKey)
    private val controlLock = Any()
    private var runJob: Job? = null

    @Volatile
    private var endpoint: Endpoint? = null

    @Volatile
    private var closed = false

    /** Joiner: tries in a row that came to nothing. */
    @Volatile
    private var attempt = 0

    override fun connect() {
        synchronized(controlLock) {
            if (closed || runJob?.isActive == true) return
            attempt = 0
            runJob = scope.launch { run() }
        }
    }

    /**
     * Drop the connection and shut the endpoint down, keeping this object
     * usable. Android tears sockets down in the background, so the app calls
     * this when it leaves the foreground and [connect] when it returns.
     */
    override fun pause() {
        synchronized(controlLock) {
            if (closed) return
            runJob?.cancel()
            runJob = null
        }
    }

    /** Tell iroh the device changed networks. Android does not tell native code. */
    override fun networkChanged() {
        val ep = endpoint ?: return
        scope.launch {
            try {
                ep.networkChange()
            } catch (_: Throwable) {
                // The endpoint was shut down in the meantime.
            }
        }
    }

    override fun send(frame: ByteArray) {
        told?.line?.send(frame)
    }

    override fun hangUp() {
        told?.line?.finish()
    }

    /** Host only: the device on the line now is the other player, and only it is let in from here on. */
    override fun giveSeat() {
        val peer = told?.peer ?: return
        if (_seat.value != peer) log("the seat goes to $peer")
        _seat.value = peer
    }

    /** Host only: let somebody else take the other seat. Whoever is on the line is hung up on. */
    override fun freeSeat() {
        _seat.value = null
        told?.line?.finish()
    }

    /** Stop for good. What is already queued is sent first, so a goodbye arrives. */
    override fun close() {
        val running = synchronized(controlLock) {
            if (closed) return
            closed = true
            runJob.also { runJob = null }
        }
        scope.launch {
            withTimeoutOrNull(LINGER_MS * 2) {
                open?.line?.let {
                    it.finish()
                    it.over.await()
                }
            }
            running?.cancel()
            running?.join()
            scope.cancel()
        }
    }

    private suspend fun run() = runLock.withLock {
        var ep: Endpoint? = null
        try {
            _status.value = Status.Starting
            while (true) {
                ep = bind()
                endpoint = ep
                val again = when (config.role) {
                    Role.HOST -> host(ep)
                    Role.JOIN -> join(ep)
                }
                if (!again) break
                endpoint = null
                shutDown(ep)
            }
        } catch (c: CancellationException) {
            throw c
        } catch (t: Throwable) {
            log("transport stopped: ${describe(t)}")
            _status.value = Status.Failed(describe(t))
        } finally {
            endpoint = null
            shutDown(ep)
            if (_status.value !is Status.Failed) _status.value = Status.Idle
        }
    }

    /** Bind, retrying while the device is offline. */
    private suspend fun bind(): Endpoint {
        var tries = 0
        while (true) {
            try {
                return Endpoint.bind(EndpointOptions(preset = presetN0(), secretKey = config.secretKey, alpns = listOf(ALPN)))
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                tries++
                log("bind failed (attempt $tries): ${describe(t)}")
                delay(backoffMs(tries))
            }
        }
    }

    /** Answer callers until cancelled. True asks to go on with a fresh endpoint. */
    private suspend fun host(ep: Endpoint): Boolean = coroutineScope {
        // The ticket is only dialable from elsewhere once the endpoint has a
        // home relay. Do not wait forever: on a network with no relay access a
        // peer on the same network can still connect by direct address.
        if (withTimeoutOrNull(ONLINE_TIMEOUT_MS) { ep.online() } == null) {
            log("no relay after ${ONLINE_TIMEOUT_MS}ms, continuing with direct addresses only")
        }
        _ticket.value = inviteFor(ep)
        _status.value = Status.WaitingForPeer

        val seating = Mutex()
        val knocking = Semaphore(MAX_KNOCKING)
        while (isActive) {
            val incoming = ep.acceptNext() ?: break
            knocking.acquire()
            // On its own, so that one slow caller does not hold up a friend coming back.
            launch {
                try {
                    admit(incoming, seating, this@coroutineScope)
                } catch (c: CancellationException) {
                    throw c
                } catch (t: Throwable) {
                    // "authentication failed" is usually not a player at all: relay
                    // servers measure the network, and their late packets land here.
                    log("a caller came to nothing, often only a relay's late probe: ${describe(t)}")
                } finally {
                    knocking.release()
                }
            }
        }
        // The endpoint stopped answering without being told to.
        delay(REBIND_PAUSE_MS)
        true
    }

    private suspend fun admit(incoming: Incoming, seating: Mutex, lines: CoroutineScope) {
        val conn = withTimeoutOrNull(STREAM_TIMEOUT_MS) { incoming.accept().connect() } ?: return
        val peer = conn.remoteId().toString()
        // Resolves once the joiner has written its greeting.
        val stream = withTimeoutOrNull(STREAM_TIMEOUT_MS) { conn.acceptBi() }
        if (stream == null) {
            conn.close(CLOSE_NORMAL, "no stream".toByteArray())
            return
        }
        val seated = !isTaken(peer) && seating.withLock {
            // The same player reconnecting, or a new caller while the seat is
            // free, replaces the line there was. That one is over, and
            // reported so, before the new one is.
            open?.job?.cancelAndJoin()
            // The seat may have been given while this caller waited its turn.
            if (isTaken(peer)) return@withLock false
            val next = Open(Line(conn, stream, log), peer)
            next.job = lines.launch(start = CoroutineStart.LAZY) {
                try {
                    talk(next)
                } finally {
                    if (isActive) _status.value = Status.WaitingForPeer
                }
            }
            open = next
            next.job?.start()
            true
        }
        if (!seated) turnAway(conn, stream, peer)
    }

    private fun isTaken(caller: String): Boolean = _seat.value.let { it != null && it != caller }

    /**
     * Tell a caller the seat is taken. They hear it as a message, and again in
     * the reason the connection closes with, which is all an older version of
     * the app looks at.
     */
    private suspend fun turnAway(conn: Connection, stream: BiStream, peer: String) {
        log("turning $peer away: the seat is taken")
        try {
            config.seatTaken?.let { stream.send().writeAll(lengthPrefixed(it)) }
            delay(LINGER_MS)
        } catch (c: CancellationException) {
            throw c
        } catch (_: Throwable) {
            // They have gone already.
        } finally {
            try {
                conn.close(CLOSE_ROOM_FULL, ROOM_FULL.toByteArray())
            } catch (_: Throwable) {
                // Already closed.
            }
        }
    }

    /** Dial until cancelled. True asks to go on with a fresh endpoint. */
    private suspend fun join(ep: Endpoint): Boolean {
        val invite = requireNotNull(config.invite) { "joining needs an invite" }
        val ticketAddr = EndpointTicket.fromString(invite).endpointAddr()
        val hostId = ticketAddr.id()
        while (!closed) {
            _status.value = Status.Dialing(attempt)
            // The relay named in a ticket goes stale if the host moves to a
            // different one, so every fourth try looks the host up by ID alone.
            // Tries are kept short: a dial begun while the host's app is in
            // the background never completes, and the sooner it is given up,
            // the sooner the next one finds the host back.
            val lookup = attempt % 4 == 3
            val addr = if (lookup) EndpointAddr(hostId, null, emptyList()) else ticketAddr
            var line: Line? = null
            var ending: String? = null
            val lasted = try {
                val conn = withTimeoutOrNull(if (lookup) LOOKUP_TIMEOUT_MS else DIAL_TIMEOUT_MS) { ep.connect(addr, ALPN) }
                if (conn == null) {
                    log("no answer (attempt $attempt${if (lookup) ", by lookup" else ""})")
                    0L
                } else {
                    val stream = conn.openBi()
                    line = Line(conn, stream, log)
                    // A stream only exists for the other side once it carries data.
                    stream.send().writeAll(GREETING)
                    val since = System.nanoTime()
                    val next = Open(line, hostId.toString())
                    open = next
                    ending = talk(next)
                    (System.nanoTime() - since) / 1_000_000
                }
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                ending = describe(t)
                log("dial failed (attempt $attempt): $ending")
                0L
            }
            if (turnedAway(line, ending)) return false
            // A line that lasted is a fresh start; one that died at once is another failed try.
            attempt = if (lasted > STABLE_MS) 0 else attempt + 1
            if (!closed) delay(backoffMs(attempt))
            // A run of failures may be this end's doing: an endpoint can hold on
            // to a way to the host that no longer works. A new one starts clean.
            if (attempt > 0 && attempt % TRIES_PER_ENDPOINT == 0) {
                log("starting over after $attempt tries")
                return true
            }
        }
        return false
    }

    /**
     * True if the host closed the connection saying the seat is taken. The
     * reason shows up either on the connection or in the error the interrupted
     * read fails with, depending on which is noticed first.
     */
    private fun turnedAway(line: Line?, ending: String?): Boolean {
        val refused = line?.closeReason()?.contains(ROOM_FULL) == true || ending?.contains(ROOM_FULL) == true
        if (refused) _status.value = Status.Failed(FULL)
        return refused
    }

    /** Pump messages both ways until the line ends. Returns how it ended. */
    private suspend fun talk(next: Open): String? {
        post {
            told = next
            listener?.onConnected()
        }
        try {
            return next.line.run(
                onPath = { _status.value = Status.Connected(next.peer, it) },
                onMessage = { body -> post { listener?.onMessage(body) } },
            )
        } finally {
            if (open === next) open = null
            post {
                if (told === next) told = null
                listener?.onDisconnected()
            }
        }
    }

    /**
     * The invite carries the endpoint ID and home relay but not the direct
     * addresses. Those are exchanged through the relay while the connection
     * is being set up, and leaving them out keeps private network addresses
     * out of chat apps and the invite short.
     */
    private fun inviteFor(ep: Endpoint): String {
        val full = ep.addr()
        val relay = full.relayUrl()
        val shared = if (relay != null) EndpointAddr(full.id(), relay, emptyList()) else full
        return EndpointTicket.fromAddr(shared).toString()
    }

    private fun post(block: () -> Unit) {
        try {
            callbacks.execute(block)
        } catch (_: Throwable) {
            // The executor was shut down while a callback was in flight.
        }
    }

    companion object {
        val ALPN: ByteArray = "carrom-p2p/1".toByteArray(Charsets.UTF_8)

        /** What a joiner is told when somebody else holds the seat. */
        const val FULL = "That game already has two players."

        private const val ROOM_FULL = "room-full"
        private const val CLOSE_ROOM_FULL = 1L

        private const val ONLINE_TIMEOUT_MS = 10_000L
        private const val DIAL_TIMEOUT_MS = 4_000L
        private const val LOOKUP_TIMEOUT_MS = 8_000L
        private const val STREAM_TIMEOUT_MS = 15_000L
        private const val STABLE_MS = 5_000L
        private const val REBIND_PAUSE_MS = 1_000L
        private const val TRIES_PER_ENDPOINT = 4

        /** Callers being answered at once. One is a friend; the rest are being told the game is full. */
        private const val MAX_KNOCKING = 8

        fun newSecretKey(): ByteArray = SecretKey.generate().toBytes()

        fun endpointIdOf(secretKey: ByteArray): String =
            SecretKey.fromBytes(secretKey).public().toString()

        /** True if [text] parses as a ticket. Used to check pasted invites. */
        fun isValidInvite(text: String): Boolean =
            runCatching { EndpointTicket.fromString(text.trim()) }.isSuccess

        /** The endpoint ID an invite points at, or null if it does not parse. */
        fun hostIdOf(invite: String): String? = runCatching {
            EndpointTicket.fromString(invite.trim()).endpointAddr().id().toString()
        }.getOrNull()
    }
}
