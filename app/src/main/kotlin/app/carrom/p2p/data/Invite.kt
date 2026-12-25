package app.carrom.p2p.data

import carrom.net.IrohTransport

/**
 * An invite is the host's iroh ticket. It is shared as a short message with a
 * `carrom://join/` link in it, and read back out of whatever the other player
 * pastes: the whole message, just the link, or the bare ticket.
 */
object Invite {
    const val SCHEME = "carrom"
    const val HOST = "join"

    private val TICKET = Regex("endpoint[a-z2-7]{40,}")

    fun link(ticket: String): String = "$SCHEME://$HOST/$ticket"

    fun message(ticket: String): String =
        "Join my carrom game. Copy this whole message, open Carrom P2P, " +
            "tap Join game, then Paste invite.\n\n${link(ticket)}"

    /** The ticket inside [text], or null if there is none that parses. */
    fun find(text: String?): String? {
        if (text.isNullOrBlank()) return null
        val candidate = TICKET.find(text.lowercase())?.value ?: return null
        return candidate.takeIf { IrohTransport.isValidInvite(it) }
    }
}
