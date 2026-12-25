package app.carrom.p2p.data

import android.content.Context
import android.util.Base64
import carrom.net.IrohTransport

/**
 * This install's iroh secret key, created once and kept. The endpoint ID is
 * derived from it, so an invite keeps working across restarts and the other
 * player can find this device again after it has been in the background.
 */
class IdentityStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("identity", Context.MODE_PRIVATE)

    val secretKey: ByteArray by lazy {
        val saved = prefs.getString(KEY, null)?.let { runCatching { Base64.decode(it, Base64.NO_WRAP) }.getOrNull() }
        if (saved != null && saved.size == 32) {
            saved
        } else {
            IrohTransport.newSecretKey().also {
                prefs.edit().putString(KEY, Base64.encodeToString(it, Base64.NO_WRAP)).apply()
            }
        }
    }

    val endpointId: String by lazy { IrohTransport.endpointIdOf(secretKey) }

    private companion object {
        const val KEY = "secret"
    }
}
