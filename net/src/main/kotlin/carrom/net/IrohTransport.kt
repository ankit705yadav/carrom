package carrom.net

import carrom.core.net.Transport
import computer.iroh.BiStream
import computer.iroh.Connection
import computer.iroh.Endpoint
import computer.iroh.EndpointAddr
import computer.iroh.EndpointOptions
import computer.iroh.EndpointTicket
import computer.iroh.SecretKey
import computer.iroh.presetN0
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicLong

/**
 * [Transport] over iroh: a direct, encrypted QUIC connection between two
 * devices, found by public key, with n0's public relays as the fallback path.
 *
 * The host binds an endpoint and waits; its [ticket] is the invite. The joiner
 * dials the ticket and redials with backoff whenever the connection drops.
 * Messages travel on one two-way stream as a 4-byte big-endian length followed
 * by the payload. A zero length is a greeting that carries no message.
 *
 * Runs on the JVM and on Android alike. On Android the app must call
 * `IrohAndroid.installAndroidContext` before the first [connect].
 */
class IrohTransport(
    private val config: Config,
    /** Where listener callbacks run, for example the main thread. */
    private val callbacks: Executor,
    private val log: (String) -> Unit = {},
) : Transport {

    enum class Role { HOST, JOIN }

    class Config(
        /** 32-byte iroh secret key. Reuse it so the endpoint ID stays stable. */
        val secretKey: ByteArray,
        val role: Role,
        /** The host's ticket. Required when joining. */
        val invite: String? = null,
        /** Host only: the one endpoint ID allowed in, once a joiner is known. */
        val allowedPeer: String? = null,
    )

    sealed interface Status {
        /** Not running: before [connect], while paused, or after [close]. */
        data object Idle : Status
        data object Starting : Status
        /** Host is reachable and nobody has joined yet. */
        data object WaitingForPeer : Status
        data class Dialing(val attempt: Int) : Status
        /** [path] says whether traffic is direct or relayed, for a debug overlay. */
        data class Connected(val peerId: String, val path: String) : Status
        /** Will not recover by retrying, for example the room is full. */
        data class Failed(val reason: String) : Status
    }

    private val _status = MutableStateFlow<Status>(Status.Idle)
    val status: StateFlow<Status> = _status

    private val _ticket = MutableStateFlow<String?>(null)
    /** Host only: the invite to share, available once the endpoint is online. */
    val ticket: StateFlow<String?> = _ticket

    private val _peerId = MutableStateFlow(config.allowedPeer)
    /** The endpoint ID of the other player, once one has connected. */
    val peerId: StateFlow<String?> = _peerId

    override var listener: Transport.Listener? = null

    @Volatile
    private var outbox: Channel<ByteArray>? = null

    override val isConnected: Boolean get() = outbox != null

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    // One run at a time: a new run waits until the previous endpoint has shut
    // down, so two endpoints never share the same key.
    private val runLock = Mutex()
    private val controlLock = Any()
    private var runJob: Job? = null

    @Volatile
    private var endpoint: Endpoint? = null

    @Volatile
    private var closed = false

    override fun connect() {
        synchronized(controlLock) {
            if (closed || runJob?.isActive == true) return
            runJob = scope.launch { run() }
        }
    }

    /**
     * Drop the connection and shut the endpoint down, keeping this object
     * usable. Android tears sockets down in the background, so the app calls
     * this when it leaves the foreground and [connect] when it returns.
     */
    fun pause() {
        synchronized(controlLock) {
            runJob?.cancel()
            runJob = null
        }
    }

    /** Tell iroh the device changed networks. Android does not tell native code. */
    fun networkChanged() {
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
        outbox?.trySend(frame)
    }

    override fun close() {
        synchronized(controlLock) {
            closed = true
            runJob?.cancel()
            runJob = null
        }
        // Let the run finish shutting the endpoint down, then drop the scope.
        scope.launch {
            runLock.withLock { }
            scope.cancel()
        }
    }

    private suspend fun run() = runLock.withLock {
        var ep: Endpoint? = null
        try {
            _status.value = Status.Starting
            ep = bind()
            endpoint = ep
            when (config.role) {
                Role.HOST -> host(ep)
                Role.JOIN -> join(ep)
            }
        } catch (c: CancellationException) {
            throw c
        } catch (t: Throwable) {
            log("transport stopped: ${describe(t)}")
            _status.value = Status.Failed(describe(t))
        } finally {
            endpoint = null
            withContext(NonCancellable) {
                val closing = ep
                if (closing != null) {
                    withTimeoutOrNull(SHUTDOWN_TIMEOUT_MS) {
                        try {
                            closing.shutdown()
                        } catch (_: Throwable) {
                            // Already closed.
                        }
                    }
                }
            }
            if (_status.value !is Status.Failed) _status.value = Status.Idle
        }
    }

    /** Bind, retrying while the device is offline. */
    private suspend fun bind(): Endpoint {
        var attempt = 0
        while (true) {
            try {
                return Endpoint.bind(
                    EndpointOptions(
                        preset = presetN0(),
                        secretKey = config.secretKey,
                        alpns = listOf(ALPN),
                    ),
                )
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                attempt++
                log("bind failed (attempt $attempt): ${describe(t)}")
                delay(backoffMs(attempt))
            }
        }
    }

    private suspend fun host(ep: Endpoint) = coroutineScope {
        // The ticket is only dialable from elsewhere once the endpoint has a
        // home relay. Do not wait forever: on a network with no relay access a
        // peer on the same network can still connect by direct address.
        if (withTimeoutOrNull(ONLINE_TIMEOUT_MS) { ep.online() } == null) {
            log("no relay after ${ONLINE_TIMEOUT_MS}ms, continuing with direct addresses only")
        }
        _ticket.value = inviteFor(ep)
        _status.value = Status.WaitingForPeer

        var session: Job? = null
        while (isActive) {
            val incoming = ep.acceptNext() ?: break
            val accepted = try {
                val conn = incoming.accept().connect()
                val peer = conn.remoteId().toString()
                val allowed = _peerId.value
                if (allowed != null && allowed != peer) {
                    log("refusing $peer: room is taken by $allowed")
                    conn.close(CLOSE_ROOM_FULL, ROOM_FULL.toByteArray())
                    null
                } else {
                    // Resolves once the joiner has written its greeting.
                    val stream = withTimeoutOrNull(STREAM_TIMEOUT_MS) { conn.acceptBi() }
                    if (stream == null) {
                        conn.close(CLOSE_NORMAL, "no stream".toByteArray())
                        null
                    } else {
                        Triple(conn, stream, peer)
                    }
                }
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                log("accept failed: ${describe(t)}")
                null
            } ?: continue

            // The same player reconnecting replaces their old session.
            session?.cancelAndJoin()
            _peerId.value = accepted.third
            session = launch {
                try {
                    runSession(accepted.first, accepted.second, accepted.third)
                } finally {
                    if (isActive) _status.value = Status.WaitingForPeer
                }
            }
        }
    }

    private suspend fun join(ep: Endpoint) {
        val invite = requireNotNull(config.invite) { "joining needs an invite" }
        val ticketAddr = EndpointTicket.fromString(invite).endpointAddr()
        val hostId = ticketAddr.id()
        _peerId.value = hostId.toString()

        var attempt = 0
        while (true) {
            _status.value = Status.Dialing(attempt)
            // The relay named in a ticket goes stale if the host moves to a
            // different one, so every fourth try looks the host up by ID alone.
            // Tries are kept short: a dial begun while the host's app is in
            // the background never completes, and the sooner it is given up,
            // the sooner the next one finds the host back.
            val lookup = attempt % 4 == 3
            val addr = if (lookup) EndpointAddr(hostId, null, emptyList()) else ticketAddr
            val conn = try {
                withTimeoutOrNull(if (lookup) LOOKUP_TIMEOUT_MS else DIAL_TIMEOUT_MS) { ep.connect(addr, ALPN) }
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                log("dial failed (attempt $attempt): ${describe(t)}")
                null
            }
            if (conn == null) {
                attempt++
                delay(backoffMs(attempt))
                continue
            }

            val stream = try {
                val bi = conn.openBi()
                // A stream only exists for the other side once it carries data.
                bi.send().writeAll(GREETING)
                bi
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                log("could not open stream: ${describe(t)}")
                null
            }
            if (stream == null) {
                if (refusedAsFull(conn)) return
                attempt++
                delay(backoffMs(attempt))
                continue
            }

            val startedAt = System.nanoTime()
            val ending = runSession(conn, stream, hostId.toString())
            if (refusedAsFull(conn, ending)) return
            // A session that lasted is a fresh start; one that died at once is
            // another failed attempt.
            val lastedMs = (System.nanoTime() - startedAt) / 1_000_000
            attempt = if (lastedMs > STABLE_SESSION_MS) 0 else attempt + 1
            delay(backoffMs(attempt))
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

    /**
     * True if the host turned this device away because someone else already
     * holds the other seat. The host says so in its closing message, which
     * shows up either as the connection's close reason or in the error the
     * interrupted read fails with, depending on which is noticed first.
     */
    private fun refusedAsFull(conn: Connection, ending: String? = null): Boolean {
        val reason = runCatching { conn.closeReason() }.getOrNull()
        val refused = reason?.contains(ROOM_FULL) == true || ending?.contains(ROOM_FULL) == true
        if (!refused) return false
        _status.value = Status.Failed("That game already has two players.")
        return true
    }

    /** Pump messages both ways until the connection ends. Returns how it ended, for the log and for [refusedAsFull]. */
    private suspend fun runSession(conn: Connection, stream: BiStream, peer: String): String? {
        var ending: String? = null
        val out = Channel<ByteArray>(Channel.UNLIMITED)
        val send = stream.send()
        val recv = stream.recv()
        try {
            coroutineScope {
                outbox = out
                _status.value = Status.Connected(peer, describePaths(conn))
                post { listener?.onConnected() }

                val writer = launch {
                    for (frame in out) send.writeAll(lengthPrefixed(frame))
                }
                // QUIC alone takes half a minute to give up on a peer that has
                // vanished (flat battery, tunnel, killed app). An empty frame
                // every couple of seconds lets each side notice within a few.
                val lastHeard = AtomicLong(System.nanoTime())
                val heartbeat = launch {
                    while (isActive) {
                        delay(HEARTBEAT_MS)
                        out.trySend(EMPTY)
                    }
                }
                val monitor = launch {
                    while (isActive) {
                        delay(PATH_POLL_MS)
                        _status.value = Status.Connected(peer, describePaths(conn))
                        if (System.nanoTime() - lastHeard.get() > SILENCE_MS * 1_000_000L) {
                            log("nothing heard for ${SILENCE_MS}ms, dropping the connection")
                            // Closing makes the read below fail, which ends the session.
                            try {
                                conn.close(CLOSE_NORMAL, "silent".toByteArray())
                            } catch (_: Throwable) {
                                // Already closed.
                            }
                            break
                        }
                    }
                }
                try {
                    while (isActive) {
                        val length = readInt(recv.readExact(4u))
                        lastHeard.set(System.nanoTime())
                        if (length == 0) continue
                        if (length < 0 || length > MAX_FRAME) error("bad frame length $length")
                        val body = recv.readExact(length.toUInt())
                        post { listener?.onMessage(body) }
                    }
                } finally {
                    writer.cancel()
                    heartbeat.cancel()
                    monitor.cancel()
                }
            }
        } catch (c: CancellationException) {
            throw c
        } catch (t: Throwable) {
            ending = describe(t)
            log("session ended: $ending")
        } finally {
            outbox = null
            out.close()
            try {
                conn.close(CLOSE_NORMAL, "bye".toByteArray())
            } catch (_: Throwable) {
                // Already closed.
            }
            post { listener?.onDisconnected() }
        }
        return ending
    }

    private fun post(block: () -> Unit) {
        try {
            callbacks.execute(block)
        } catch (_: Throwable) {
            // The executor was shut down while a callback was in flight.
        }
    }

    private fun describePaths(conn: Connection): String = try {
        val paths = conn.paths()
        val selected = paths.firstOrNull { it.isSelected } ?: paths.firstOrNull()
        when {
            selected == null -> "connecting"
            selected.isRelay -> "relayed ${selected.rttMs}ms"
            selected.isIp -> "direct ${selected.rttMs}ms"
            else -> "unknown"
        }
    } catch (_: Throwable) {
        "unknown"
    }

    companion object {
        val ALPN: ByteArray = "carrom-p2p/1".toByteArray(Charsets.UTF_8)

        /** Largest message accepted. A full board state is well under 2 KB. */
        const val MAX_FRAME = 64 * 1024

        private val GREETING = byteArrayOf(0, 0, 0, 0)
        private const val ROOM_FULL = "room-full"
        private const val CLOSE_NORMAL = 0L
        private const val CLOSE_ROOM_FULL = 1L

        private const val ONLINE_TIMEOUT_MS = 10_000L
        private const val DIAL_TIMEOUT_MS = 4_000L
        private const val LOOKUP_TIMEOUT_MS = 8_000L
        private const val STREAM_TIMEOUT_MS = 15_000L
        private const val SHUTDOWN_TIMEOUT_MS = 3_000L
        private const val STABLE_SESSION_MS = 5_000L
        private const val PATH_POLL_MS = 1_000L
        private const val HEARTBEAT_MS = 2_500L
        private const val SILENCE_MS = 8_000L
        private val EMPTY = ByteArray(0)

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

        private fun backoffMs(attempt: Int): Long = when {
            attempt <= 1 -> 300L
            attempt == 2 -> 600L
            attempt == 3 -> 1_200L
            attempt == 4 -> 2_000L
            else -> 3_000L
        }

        private fun lengthPrefixed(frame: ByteArray): ByteArray {
            val n = frame.size
            val out = ByteArray(4 + n)
            out[0] = (n ushr 24).toByte()
            out[1] = (n ushr 16).toByte()
            out[2] = (n ushr 8).toByte()
            out[3] = n.toByte()
            frame.copyInto(out, 4)
            return out
        }

        private fun readInt(b: ByteArray): Int =
            ((b[0].toInt() and 0xff) shl 24) or
                ((b[1].toInt() and 0xff) shl 16) or
                ((b[2].toInt() and 0xff) shl 8) or
                (b[3].toInt() and 0xff)

        private fun describe(t: Throwable): String = t.message ?: t.toString()
    }
}
