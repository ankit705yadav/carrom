package app.carrom.p2p

import android.content.Context

/** A release has no showcase: see the one in src/debug. */
object Showcase {
    @Suppress("UNUSED_PARAMETER")
    fun open(model: AppViewModel, context: Context, name: String): Boolean = false
}
