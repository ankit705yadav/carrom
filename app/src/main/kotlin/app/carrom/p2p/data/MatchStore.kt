package app.carrom.p2p.data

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
    /** Host only: the guest's endpoint ID, the one device let back in. */
    val peer: String?,
)

/**
 * The match in progress, written after every settled shot so that a killed
 * app comes back to the same board.
 */
class MatchStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("match", Context.MODE_PRIVATE)

    fun save(mode: Mode, state: GameState, invite: String?, peer: String?) {
        prefs.edit()
            .putString(KEY_MODE, mode.name)
            .putString(KEY_STATE, Protocol.encodeState(state))
            .putString(KEY_INVITE, invite)
            .putString(KEY_PEER, peer)
            .apply()
    }

    fun load(): SavedMatch? {
        val mode = prefs.getString(KEY_MODE, null)?.let { name -> Mode.entries.firstOrNull { it.name == name } } ?: return null
        val state = prefs.getString(KEY_STATE, null)?.let { Protocol.decodeState(it) } ?: return null
        val invite = prefs.getString(KEY_INVITE, null)
        if (mode == Mode.GUEST && invite == null) return null
        return SavedMatch(mode, state, invite, prefs.getString(KEY_PEER, null))
    }

    fun clear() {
        prefs.edit().clear().apply()
    }

    private companion object {
        const val KEY_MODE = "mode"
        const val KEY_STATE = "state"
        const val KEY_INVITE = "invite"
        const val KEY_PEER = "peer"
    }
}
