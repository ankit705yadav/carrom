package app.carrom.p2p.data

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Whether the player wants to hear the game, to feel it, and to hear voice notes without asking. All of it, until told otherwise. */
class Senses(context: Context, file: String = "senses") {
    private val prefs = context.applicationContext.getSharedPreferences(file, Context.MODE_PRIVATE)

    var sounds by mutableStateOf(prefs.getBoolean(SOUNDS, true))
        private set
    var touch by mutableStateOf(prefs.getBoolean(TOUCH, true))
        private set

    /** Voice notes play as they arrive, unless the phone is on silent. */
    var aloud by mutableStateOf(prefs.getBoolean(ALOUD, true))
        private set

    fun chooseSounds(on: Boolean) {
        sounds = on
        prefs.edit().putBoolean(SOUNDS, on).apply()
    }

    fun chooseTouch(on: Boolean) {
        touch = on
        prefs.edit().putBoolean(TOUCH, on).apply()
    }

    fun chooseAloud(on: Boolean) {
        aloud = on
        prefs.edit().putBoolean(ALOUD, on).apply()
    }

    private companion object {
        const val SOUNDS = "sounds"
        const val TOUCH = "touch"
        const val ALOUD = "aloud"
    }
}
