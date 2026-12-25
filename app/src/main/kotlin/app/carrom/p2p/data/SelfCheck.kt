package app.carrom.p2p.data

import android.content.Context
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import carrom.core.match.DeterminismCheck
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Whether this phone works shots out exactly as every other device does.
 *
 * Only the shot crosses the network, and each phone works out for itself where
 * the coins stop. That only holds if every processor gives the same answer to
 * the last bit, so each install plays a fixed run of shots once and compares
 * the outcome with the one the build machine got. Nothing is sent anywhere.
 */
class SelfCheck(context: Context, private val scope: CoroutineScope) {
    enum class Result { UNKNOWN, RUNNING, SAME, DIFFERENT }

    private val prefs = context.applicationContext.getSharedPreferences("check", Context.MODE_PRIVATE)

    // A new version of the app or of Android is a new question.
    private val asked = "${context.packageManager.getPackageInfo(context.packageName, 0).versionName}/${Build.VERSION.SDK_INT}/${DeterminismCheck.GOLDEN}"
    private var job: Job? = null

    var result by mutableStateOf(
        when (prefs.getString(asked, null)) {
            "same" -> Result.SAME
            "different" -> Result.DIFFERENT
            else -> Result.UNKNOWN
        },
    )
        private set

    /** Check once per version, a little after the app has opened, so that it does not slow the first screen. */
    fun onStart() {
        if (result == Result.UNKNOWN) run(after = 4_000L)
    }

    fun run(after: Long = 0L) {
        if (job?.isActive == true) return
        result = Result.RUNNING
        job = scope.launch {
            delay(after)
            val same = withContext(Dispatchers.Default) {
                // Not in a hurry, and a game may be on the screen.
                Thread.currentThread().priority = Thread.MIN_PRIORITY
                try {
                    DeterminismCheck.run() == DeterminismCheck.GOLDEN
                } finally {
                    Thread.currentThread().priority = Thread.NORM_PRIORITY
                }
            }
            result = if (same) Result.SAME else Result.DIFFERENT
            prefs.edit().clear().putString(asked, if (same) "same" else "different").apply()
        }
    }
}
