package carrom.net

import carrom.core.net.Transport
import kotlinx.coroutines.flow.StateFlow

/**
 * A [Transport] between two phones, with what a screen wants to know about
 * it and what a game does to it besides sending. [IrohTransport] is the real
 * one. The rest of the app knows only this, so a made-up connection can stand
 * in when its screens are being looked at.
 */
interface Link : Transport {
    val status: StateFlow<IrohTransport.Status>

    /** Host: the invite, once the endpoint knows its address. */
    val ticket: StateFlow<String?>

    /** Host: who holds the other seat, or null while it is free. */
    val seat: StateFlow<String?>

    /** Let go of the network while the app is out of sight. [connect] takes it up again. */
    fun pause()

    fun networkChanged()

    /** Host: the caller on the line now is the other player. */
    fun giveSeat()

    /** Host: whoever comes next with the invite may have the seat. */
    fun freeSeat()
}
