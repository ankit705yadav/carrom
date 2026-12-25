package app.carrom.p2p.data

import carrom.core.net.Protocol
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long

/** A version of the app that can be had: where its APK is, how large, and what its bytes add up to. */
data class Release(val version: String, val url: String, val size: Long, val sha256: String)

/** Reading what GitHub says about the newest release. */
object Releases {
    private const val HOME = "ankit705yadav/carrom"
    const val REPO = "https://github.com/$HOME"
    const val LATEST = "https://api.github.com/repos/$HOME/releases/latest"
    private const val FILES = "$REPO/releases/download/"

    /** An answer or an APK larger than this is not one of ours. */
    const val MAX_ANSWER = 1 shl 20
    private const val MAX_APK = 200L shl 20

    /** The release in [answer] if it is newer than [current] and has an APK that can be checked, otherwise null. */
    fun newer(answer: String, current: String): Release? = try {
        val it = Protocol.json.parseToJsonElement(answer).jsonObject
        val version = it.text("tag_name").removePrefix("v")
        if (!isNewer(version, current)) null else it.getValue("assets").jsonArray.map { a -> a.jsonObject }
            .filter { a -> a.text("name").endsWith(".apk") }
            .map { a -> Release(version, a.text("browser_download_url"), a.getValue("size").jsonPrimitive.long, a.text("digest").removePrefix("sha256:").lowercase()) }
            .singleOrNull { r -> r.url.startsWith(FILES) && r.size in 1..MAX_APK && SHA256.matches(r.sha256) }
    } catch (_: Exception) {
        null
    }

    private fun JsonObject.text(key: String) = getValue(key).jsonPrimitive.content

    /** Number by number, so that 0.10.0 comes after 0.9.1. Anything that is not such a version is not newer. */
    fun isNewer(version: String, than: String): Boolean {
        val a = numbers(version) ?: return false
        val b = numbers(than) ?: return false
        for (i in 0 until maxOf(a.size, b.size)) {
            val d = a.getOrElse(i) { 0 }.compareTo(b.getOrElse(i) { 0 })
            if (d != 0) return d > 0
        }
        return false
    }

    private fun numbers(version: String): List<Int>? =
        if (VERSION.matches(version)) version.split('.').map { it.toInt() } else null

    private val VERSION = Regex("[0-9]{1,6}(\\.[0-9]{1,6}){1,3}")
    private val SHA256 = Regex("[0-9a-f]{64}")
}
