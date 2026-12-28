package carrom.core.net

/**
 * Two [Transport]s joined inside one process, for tests. Nothing moves until
 * [pump] is called, so a test decides exactly when messages arrive, and
 * [drop] and [restore] stand in for a lost and regained connection. An end
 * that hangs up or closes is cut off at the end of the next [pump].
 */
class MemoryLink {
    val a: Transport = End()
    val b: Transport = End()

    private var up = false

    init {
        (a as End).other = b as End
        b.other = a
    }

    private inner class End : Transport {
        lateinit var other: End
        val inbox = ArrayDeque<ByteArray>()
        var wanted = false

        override var listener: Transport.Listener? = null
        override val isConnected: Boolean get() = up

        override fun connect() {
            wanted = true
            if (!up && other.wanted) {
                up = true
                listener?.onConnected()
                other.listener?.onConnected()
            }
        }

        override fun send(frame: ByteArray) {
            if (up) other.inbox.addLast(frame.copyOf())
        }

        override fun hangUp() {
            if (up) hangingUp = true
        }

        override fun close() {
            wanted = false
            // What was queued still arrives, as it does on a real connection.
            if (up) hangingUp = true
        }
    }

    /** One end has asked to hang up: the connection goes once the queues are empty. */
    private var hangingUp = false

    /**
     * Deliver queued messages, including replies, until both sides are quiet
     * or [most] have gone through. Returns how many did.
     */
    fun pump(most: Int = Int.MAX_VALUE): Int {
        var delivered = 0
        val ends = listOf(a as End, b as End)
        var busy = true
        while (busy) {
            busy = false
            for (end in ends) {
                while (delivered < most) {
                    val frame = end.inbox.removeFirstOrNull() ?: break
                    end.listener?.onMessage(frame)
                    delivered++
                    busy = true
                }
            }
        }
        if (hangingUp && delivered < most) drop()
        return delivered
    }

    /** Lose the connection. Anything still queued is lost with it. */
    fun drop() {
        hangingUp = false
        if (!up) return
        up = false
        (a as End).inbox.clear()
        (b as End).inbox.clear()
        a.listener?.onDisconnected()
        b.listener?.onDisconnected()
    }

    fun restore() {
        if (up) return
        up = true
        a.listener?.onConnected()
        b.listener?.onConnected()
    }
}
