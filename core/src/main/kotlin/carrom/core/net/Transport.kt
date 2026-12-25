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

    /**
     * End the connection there is now, once what is queued has been sent. The
     * transport itself carries on: a host waits for the next caller, a joiner
     * dials again.
     */
    fun hangUp()

    /** Stop for good and release everything. What is queued is sent first. */
    fun close()

    interface Listener {
        fun onConnected()
        fun onMessage(frame: ByteArray)
        fun onDisconnected()
    }
}
