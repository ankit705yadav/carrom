package app.carrom.p2p.data

import carrom.net.IrohTransport

/**
 * An invite is the host's iroh ticket. It is shared as a web link, because chat
 * apps make those tappable and cameras open them. Android gives the link to this
 * app if it is installed; otherwise a small page says how to get it.
 *
 * The ticket is behind the `#`, which a browser keeps to itself: whoever runs
 * the page never sees it. `carrom://join/` links, which came before, still work.
 */
object Invite {
    const val PAGE = "https://ankit705yadav.github.io/carrom/"

    private val TICKET = Regex("endpoint[a-z2-7]{40,}")

    fun link(ticket: String): String = "$PAGE#$ticket"

    fun message(ticket: String): String =
        "Join my carrom game: tap this link.\n\n${link(ticket)}\n\n" +
            "If the game does not open, copy this whole message, open Carrom P2P, tap Join game, then Paste invite."

    /** The ticket inside [text], or null if there is none that parses. It may be a whole message, a link of either kind, or bare. */
    fun find(text: String?): String? = looksLike(text)?.takeIf { IrohTransport.isValidInvite(it) }

    /** What has the shape of a ticket, before iroh has read it. */
    internal fun looksLike(text: String?): String? = text?.let { TICKET.find(it.lowercase())?.value }
}
