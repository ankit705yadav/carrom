package app.carrom.p2p.data

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import androidx.core.content.edit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlin.coroutines.coroutineContext

/** How far a new version has got. */
sealed interface Update {
    val release: Release

    /** There is one. */
    data class Offered(override val release: Release) : Update

    /** It is being fetched, [done] of 100. */
    data class Coming(override val release: Release, val done: Int) : Update

    /** It is here, and Android is asking the player whether to install it. */
    data class Ready(override val release: Release) : Update

    data class Failed(override val release: Release, val why: String) : Update
}

/**
 * Looks at most once a day whether there is a newer version on GitHub, and
 * fetches and installs it when the player says so. Only the question is sent,
 * and nothing about the player or their games.
 *
 * Before Android is handed the file it has to have the size and checksum that
 * GitHub gave, and be this app in a later version. Android itself then refuses
 * anything not signed with the same key, and asks the player.
 */
class Updater(private val context: Context, private val scope: CoroutineScope) {
    private val prefs = context.getSharedPreferences("updates", Context.MODE_PRIVATE)
    private val folder = File(context.cacheDir, "update")
    private val mine: PackageInfo = context.packageManager.getPackageInfo(context.packageName, 0)
    val version: String = mine.versionName ?: "0.0"
    private var job: Job? = null

    /** Asked to install before Android lets this app do so. Taken up again when the player is back from the settings. */
    private var waiting: Release? = null

    /** What there is to say on the first screen, or null. */
    var update by mutableStateOf<Update?>(null)
        private set

    /** The answer to the last time the player asked for themselves. */
    var answer by mutableStateOf<String?>(null)
        private set

    var looks by mutableStateOf(prefs.getBoolean(LOOKS, true))
        private set

    private val told = Told()

    init {
        ContextCompat.registerReceiver(context, told, IntentFilter(TOLD), ContextCompat.RECEIVER_NOT_EXPORTED)
        if (looks) known()?.takeIf { it.version != prefs.getString(LATER, null) }?.let { update = Update.Offered(it) }
        // Whatever was fetched last time has been installed, or can be fetched again.
        if (update == null) folder.deleteRecursively()
    }

    private fun known(): Release? = prefs.getString(ANSWER, null)?.let { Releases.newer(it, version) }

    /** The app is in front. Look, if it is time to. */
    fun onStart() {
        waiting?.let { if (context.packageManager.canRequestPackageInstalls()) install(it) }
        waiting = null
        val since = System.currentTimeMillis() - prefs.getLong(LOOKED, 0)
        if (looks && since !in 0 until EVERY_MS) look(asked = false)
    }

    fun allowLooking(yes: Boolean) {
        looks = yes
        answer = null
        prefs.edit { putBoolean(LOOKS, yes) }
        if (!yes && job?.isActive != true) update = null
    }

    /** With [asked] the player wants to know now, and is told if there is nothing new. */
    fun look(asked: Boolean) {
        if (job?.isActive == true) return
        if (asked) answer = "Looking."
        job = scope.launch {
            val said = try {
                withContext(Dispatchers.IO) { read(Releases.LATEST) }
            } catch (_: IOException) {
                // Offline, most likely. The next start will do.
                if (asked) answer = "GitHub cannot be reached right now."
                return@launch
            }
            prefs.edit { putLong(LOOKED, System.currentTimeMillis()).putString(ANSWER, said) }
            val found = Releases.newer(said, version)
            if (asked) answer = if (found == null) "You have the newest version." else "Carrom ${found.version} is out. You can get it from the first screen."
            update = found?.takeIf { asked || it.version != prefs.getString(LATER, null) }?.let { Update.Offered(it) }
        }
    }

    /** Say no more about this version. */
    fun later() {
        val u = update ?: return
        job?.cancel()
        prefs.edit { putString(LATER, u.release.version) }
        update = null
        scope.launch(Dispatchers.IO) { folder.deleteRecursively() }
    }

    /** Stop fetching. */
    fun stop() {
        job?.cancel()
        update = update?.let { Update.Offered(it.release) }
    }

    /**
     * Fetch the new version and hand it to Android. False if the player first
     * has to allow this app to install others, which only the settings can do.
     */
    fun start(): Boolean {
        val release = update?.release ?: return true
        if (!context.packageManager.canRequestPackageInstalls()) {
            waiting = release
            return false
        }
        install(release)
        return true
    }

    private fun install(release: Release) {
        job?.cancel()
        update = Update.Coming(release, 0)
        job = scope.launch {
            update = try {
                withContext(Dispatchers.IO) {
                    val apk = File(folder, "carrom-${release.version}.apk")
                    if (!isWhole(apk, release)) fetch(release, apk)
                    if (!isNext(apk)) throw Wrong()
                    handOver(apk)
                }
                Update.Ready(release)
            } catch (_: Wrong) {
                folder.deleteRecursively()
                Update.Failed(release, "What arrived is not the file it should be, so it was thrown away.")
            } catch (_: IOException) {
                Update.Failed(release, "The download stopped. Check your connection.")
            }
        }
    }

    private class Wrong : Exception()

    private fun open(url: String): HttpURLConnection = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = 15_000
        readTimeout = 20_000
        setRequestProperty("User-Agent", "carrom-p2p")
    }

    private fun read(url: String): String {
        val line = open(url)
        try {
            if (line.responseCode != 200) throw IOException("answered ${line.responseCode}")
            return line.inputStream.use { from ->
                val held = java.io.ByteArrayOutputStream()
                val part = ByteArray(8192)
                while (true) {
                    val n = from.read(part)
                    if (n < 0) break
                    held.write(part, 0, n)
                    if (held.size() > Releases.MAX_ANSWER) throw IOException("too long")
                }
                held.toString("UTF-8")
            }
        } finally {
            line.disconnect()
        }
    }

    private suspend fun fetch(release: Release, apk: File) {
        folder.deleteRecursively()
        folder.mkdirs()
        val part = File(folder, "part")
        val line = open(release.url)
        try {
            if (line.responseCode != 200) throw IOException("answered ${line.responseCode}")
            var got = 0L
            var said = 0
            line.inputStream.use { from ->
                part.outputStream().use { to ->
                    val piece = ByteArray(64 * 1024)
                    while (true) {
                        coroutineContext.ensureActive()
                        val n = from.read(piece)
                        if (n < 0) break
                        to.write(piece, 0, n)
                        got += n
                        if (got > release.size) throw Wrong()
                        val done = (got * 100 / release.size).toInt()
                        if (done != said) {
                            said = done
                            withContext(Dispatchers.Main) { if (update is Update.Coming) update = Update.Coming(release, done) }
                        }
                    }
                }
            }
            if (got < release.size) throw IOException("cut short")
        } finally {
            line.disconnect()
        }
        if (!isWhole(part, release)) throw Wrong()
        if (!part.renameTo(apk)) throw IOException("no room")
    }

    private fun isWhole(file: File, release: Release): Boolean {
        if (file.length() != release.size) return false
        val sum = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { from ->
            val piece = ByteArray(64 * 1024)
            while (true) {
                val n = from.read(piece)
                if (n < 0) break
                sum.update(piece, 0, n)
            }
        }
        return sum.digest().joinToString("") { "%02x".format(it) } == release.sha256
    }

    /** This app, in a later version. */
    private fun isNext(apk: File): Boolean {
        val it = context.packageManager.getPackageArchiveInfo(apk.path, 0) ?: return false
        return it.packageName == context.packageName && number(it) > number(mine)
    }

    @Suppress("DEPRECATION")
    private fun number(p: PackageInfo): Long = if (Build.VERSION.SDK_INT >= 28) p.longVersionCode else p.versionCode.toLong()

    private fun handOver(apk: File) {
        val installer = context.packageManager.packageInstaller
        // One that was left unanswered is of no more use.
        for (old in installer.mySessions) {
            try {
                installer.abandonSession(old.sessionId)
            } catch (_: SecurityException) {
                // Already over.
            }
        }
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setAppPackageName(context.packageName)
        params.setSize(apk.length())
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            session.openWrite("carrom", 0, apk.length()).use { to ->
                apk.inputStream().use { it.copyTo(to) }
                session.fsync(to)
            }
            // Android fills in what became of it, so it has to be allowed to change this.
            val change = if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
            val told = PendingIntent.getBroadcast(context, id, Intent(TOLD).setPackage(context.packageName), PendingIntent.FLAG_UPDATE_CURRENT or change)
            session.commit(told.intentSender)
        }
    }

    /** Hears from Android how the installing goes. If it goes well there is nothing to hear: the app is closed for it. */
    private inner class Told : BroadcastReceiver() {
        override fun onReceive(from: Context, intent: Intent) {
            val release = update?.release ?: return
            when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
                PackageInstaller.STATUS_PENDING_USER_ACTION ->
                    IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java)?.let { context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                PackageInstaller.STATUS_SUCCESS -> update = null
                // They said no, or not yet.
                PackageInstaller.STATUS_FAILURE_ABORTED -> update = Update.Offered(release)
                PackageInstaller.STATUS_FAILURE_STORAGE -> update = Update.Failed(release, "There is not enough room on this phone.")
                else -> update = Update.Failed(release, "Android would not install it.")
            }
        }
    }

    fun close() = context.unregisterReceiver(told)

    /** To be photographed. */
    fun showForTest(shown: Update?) {
        update = shown
    }

    private companion object {
        const val TOLD = "app.carrom.p2p.INSTALL"
        const val LOOKS = "looks"
        const val LOOKED = "looked"
        const val ANSWER = "answer"
        const val LATER = "later"
        const val EVERY_MS = 24 * 60 * 60 * 1000L
    }
}
