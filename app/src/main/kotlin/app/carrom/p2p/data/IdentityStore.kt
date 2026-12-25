package app.carrom.p2p.data

import android.annotation.SuppressLint
import android.content.Context
import android.util.Base64
import carrom.core.net.Names
import carrom.net.IrohTransport

/**
 * Who this install is: an iroh secret key, created once and kept, and the name
 * the player typed. The endpoint ID comes from the key, so an invite keeps
 * working across restarts and the other player finds this device again after
 * it has been in the background.
 */
class IdentityStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("identity", Context.MODE_PRIVATE)

    @delegate:SuppressLint("ApplySharedPref")
    val secretKey: ByteArray by lazy {
        val saved = prefs.getString(KEY, null)?.let { runCatching { Base64.decode(it, Base64.NO_WRAP) }.getOrNull() }
        if (saved != null && saved.size == 32) {
            saved
        } else {
            // On disk before it is used: an invite made from a key that is then lost would be dead.
            IrohTransport.newSecretKey().also { prefs.edit().putString(KEY, Base64.encodeToString(it, Base64.NO_WRAP)).commit() }
        }
    }

    val endpointId: String by lazy { IrohTransport.endpointIdOf(secretKey) }

    /** What the player calls themselves, or null if they have never been asked. */
    var name: String?
        get() = prefs.getString(NAME, null)
        set(value) = prefs.edit().putString(NAME, value?.let(Names::clean)?.ifEmpty { null }).apply()

    private companion object {
        const val KEY = "secret"
        const val NAME = "name"
    }
}
