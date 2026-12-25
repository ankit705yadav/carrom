package carrom.net

import computer.iroh.BiStream
import computer.iroh.Connection
import computer.iroh.Endpoint
import computer.iroh.SecretKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/** A zero length: tells the other side a stream exists, or that this side is still alive. */
internal val GREETING = byteArrayOf(0, 0, 0, 0)
private val EMPTY = ByteArray(0)

/** Largest message accepted. A full board is well under 2 KB; a piece of a voice note is under 9. */
internal const val MAX_FRAME = 64 * 1024

internal const val CLOSE_NORMAL = 0L
private const val PATH_POLL_MS = 1_000L
private const val HEARTBEAT_MS = 2_500L
private const val SILENCE_MS = 8_000L
private const val SHUTDOWN_TIMEOUT_MS = 3_000L

/** How long a finished line stays open so that its last messages arrive. */
internal const val LINGER_MS = 800L

/**
 * One key, one endpoint. Leaving a game and starting another at once would
 * otherwise put two endpoints with the same identity on the network.
 */
private val keyLocks = ConcurrentHashMap<String, Mutex>()

internal fun lockFor(secretKey: ByteArray): Mutex =
    keyLocks.getOrPut(SecretKey.fromBytes(secretKey).public().toString()) { Mutex() }

internal suspend fun shutDown(ep: Endpoint?) {
    ep ?: return
    withContext(NonCancellable) {
        withTimeoutOrNull(SHUTDOWN_TIMEOUT_MS) {
            try {
                ep.shutdown()
            } catch (_: Throwable) {
                // Already closed.
            }
        }
    }
}

/**
 * One live connection carrying messages both ways on one stream, each as a
 * 4-byte big-endian length and then the payload.
 */
internal class Line(private val conn: Connection, private val stream: BiStream, private val log: (String) -> Unit) {
    private val out = Channel<ByteArray>(Channel.UNLIMITED)

    /** Completes when [run] has returned. */
    val over = CompletableDeferred<Unit>()

    fun send(frame: ByteArray) {
        out.trySend(frame)
    }

    /** Send what is queued, then hang up. */
    fun finish() {
        out.close()
    }

    /**
     * Pump until the connection ends or [finish] has run its course. Returns
     * how it ended, for the log and for telling a refusal from a dropped line.
     */
    suspend fun run(onPath: (String) -> Unit, onMessage: (ByteArray) -> Unit): String? {
        var ending: String? = null
        val send = stream.send()
        val recv = stream.recv()
        try {
            coroutineScope {
                onPath(describePath(conn))
                val writer = launch {
                    for (frame in out) send.writeAll(lengthPrefixed(frame))
                    delay(LINGER_MS)
                    hangUp("bye")
                }
                // QUIC alone takes half a minute to give up on a phone that has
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
                        onPath(describePath(conn))
                        if (System.nanoTime() - lastHeard.get() > SILENCE_MS * 1_000_000L) {
                            log("nothing heard for ${SILENCE_MS}ms, dropping the connection")
                            // Closing makes the read below fail, which ends the line.
                            hangUp("silent")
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
                        onMessage(recv.readExact(length.toUInt()))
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
            log("line ended: $ending")
        } finally {
            out.close()
            hangUp("bye")
            over.complete(Unit)
        }
        return ending
    }

    /** Why the other side closed the connection, if it has and said why. */
    fun closeReason(): String? = runCatching { conn.closeReason() }.getOrNull()

    private fun hangUp(why: String) {
        try {
            conn.close(CLOSE_NORMAL, why.toByteArray())
        } catch (_: Throwable) {
            // Already closed.
        }
    }
}

private fun describePath(conn: Connection): String = try {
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

internal fun backoffMs(attempt: Int): Long = when {
    attempt <= 1 -> 300L
    attempt == 2 -> 600L
    attempt == 3 -> 1_200L
    attempt == 4 -> 2_000L
    else -> 3_000L
}

internal fun describe(t: Throwable): String = t.message ?: t.toString()

internal fun lengthPrefixed(frame: ByteArray): ByteArray {
    val n = frame.size
    val out = ByteArray(4 + n)
    for (i in 0 until 4) out[i] = (n ushr (24 - 8 * i)).toByte()
    frame.copyInto(out, 4)
    return out
}

private fun readInt(b: ByteArray): Int = b.fold(0) { n, x -> (n shl 8) or (x.toInt() and 0xff) }
