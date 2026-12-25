package carrom.core.net

/**
 * A two-party pipe that delivers whole messages, in order, without loss, for
 * as long as it is connected.
 *
 * An implementation keeps trying to reach the peer from [connect] until
 * [close], including after a drop, so the layer above only reacts to
 * [Listener.onConnected] and [Listener.onDisconnected]. All listener calls
 * arrive on one thread.
 */
interface Transport {
    var listener: Listener?

    val isConnected: Boolean

    /** Start reaching the peer. Safe to call again after a pause. */
    fun connect()

    /** Queue a message. Dropped without error while disconnected. */
    fun send(frame: ByteArray)

    /** Stop for good and release everything. */
    fun close()

    interface Listener {
        fun onConnected()
        fun onMessage(frame: ByteArray)
        fun onDisconnected()
    }
}
