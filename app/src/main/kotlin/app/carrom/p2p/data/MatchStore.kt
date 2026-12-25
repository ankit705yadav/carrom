package app.carrom.p2p.data

import android.annotation.SuppressLint
import android.content.Context
import carrom.core.net.Protocol
import carrom.core.rules.GameState

/** How a match is being played on this device. */
enum class Mode { LOCAL, HOST, GUEST }

class SavedMatch(
    val mode: Mode,
    val state: GameState,
    /** Guest only: the host's invite, to dial again. */
    val invite: String?,
    /** Host only: the endpoint ID that holds the other seat, the one device let back in. */
    val peer: String?,
    /** What the other player calls themselves. */
    val peerName: String = "",
    /** The other player has left the game for good. */
    val left: Boolean = false,
)

/**
 * The match in progress, written after every settled shot so that a killed
 * app comes back to the same board.
 *
 * Written with commit(), which returns once it is on disk. That costs the main
 * thread a few milliseconds between shots, and a phone killed straight after
 * a shot then comes back to the board its opponent also holds.
 */
@SuppressLint("ApplySharedPref")
class MatchStore(context: Context, file: String = "match") {
    private val prefs = context.applicationContext.getSharedPreferences(file, Context.MODE_PRIVATE)

    fun save(match: SavedMatch) {
        prefs.edit()
            .putString(KEY_MODE, match.mode.name)
            .putString(KEY_STATE, Protocol.encodeState(match.state))
            .putString(KEY_INVITE, match.invite)
            .putString(KEY_PEER, match.peer)
            .putString(KEY_PEER_NAME, match.peerName)
            .putBoolean(KEY_LEFT, match.left)
            .commit()
    }

    fun load(): SavedMatch? {
        val mode = prefs.getString(KEY_MODE, null)?.let { name -> Mode.entries.firstOrNull { it.name == name } } ?: return null
        val state = prefs.getString(KEY_STATE, null)?.let { Protocol.decodeState(it) } ?: return null
        val invite = prefs.getString(KEY_INVITE, null)
        if (mode == Mode.GUEST && invite == null) return null
        return SavedMatch(
            mode,
            state,
            invite,
            prefs.getString(KEY_PEER, null),
            prefs.getString(KEY_PEER_NAME, null).orEmpty(),
            prefs.getBoolean(KEY_LEFT, false),
        )
    }

    fun clear() {
        prefs.edit().clear().commit()
    }

    private companion object {
        const val KEY_MODE = "mode"
        const val KEY_STATE = "state"
        const val KEY_INVITE = "invite"
        const val KEY_PEER = "peer"
        const val KEY_PEER_NAME = "peerName"
        const val KEY_LEFT = "left"
    }
}
