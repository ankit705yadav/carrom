package app.carrom.p2p.data

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Whether the player wants to hear the game and to feel it. Both, until told otherwise. */
class Senses(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("senses", Context.MODE_PRIVATE)

    var sounds by mutableStateOf(prefs.getBoolean(SOUNDS, true))
        private set
    var touch by mutableStateOf(prefs.getBoolean(TOUCH, true))
        private set

    fun chooseSounds(on: Boolean) {
        sounds = on
        prefs.edit().putBoolean(SOUNDS, on).apply()
    }

    fun chooseTouch(on: Boolean) {
        touch = on
        prefs.edit().putBoolean(TOUCH, on).apply()
    }

    private companion object {
        const val SOUNDS = "sounds"
        const val TOUCH = "touch"
    }
}
