package carrom.core.net

import kotlinx.serialization.Serializable
import java.io.ByteArrayOutputStream
import java.util.Base64

/**
 * A few seconds of speech: AAC-LC, one channel at 16 kHz, in ADTS frames. Every
 * frame says how long it is and holds the same 1024 samples, so what arrives
 * from another phone can be checked from end to end, and its length counted,
 * without decoding it or taking anyone's word.
 */
object VoiceNote {
    const val RATE = 16_000
    const val BITS_PER_SECOND = 24_000

    /** The longest that can be recorded, and the shortest that is not a slip of the finger. */
    const val MAX_MS = 15_000
    const val MIN_MS = 600

    /** A recorder stops a moment after it is told to, so a little more than [MAX_MS] may arrive. */
    const val LONGEST_MS = MAX_MS + 1_000

    /** Twice what [LONGEST_MS] should take. Encoders treat the rate they are given as advice. */
    const val MAX_BYTES = 96 * 1024

    /** Most notes one player can send in [WINDOW_NANOS]. */
    const val MOST = 3
    const val WINDOW_NANOS = 30_000_000_000L

    private const val SAMPLES = 1024
    private const val HEADER = 7
    private const val LOW_COMPLEXITY = 1
    private const val AT_16_KHZ = 8

    /** How long it lasts in milliseconds, or null if it is anything but what is described above. */
    fun lengthMs(sound: ByteArray): Int? {
        if (sound.isEmpty() || sound.size > MAX_BYTES) return null
        var at = 0
        var frames = 0
        while (at < sound.size) {
            if (sound.size - at < HEADER) return null
            val b = IntArray(HEADER) { sound[at + it].toInt() and 0xff }
            // Twelve set bits, and two for a layer that is always nought.
            if (b[0] != 0xff || b[1] and 0xf6 != 0xf0) return null
            val profile = b[2] shr 6
            val rate = b[2] shr 2 and 15
            val channels = (b[2] and 1 shl 2) or (b[3] shr 6)
            val size = (b[3] and 3 shl 11) or (b[4] shl 3) or (b[5] shr 5)
            val more = b[6] and 3
            if (profile != LOW_COMPLEXITY || rate != AT_16_KHZ || channels != 1 || more != 0) return null
            if (size <= HEADER || size > sound.size - at) return null
            at += size
            frames++
        }
        return (frames * SAMPLES * 1000L / RATE).toInt().takeIf { it <= LONGEST_MS }
    }

    /** What stands in the chat for a note. */
    fun label(ms: Int): String = "\uD83C\uDFA4 Voice note, ${seconds(ms)} s"

    fun seconds(ms: Int): Int = ((ms + 500) / 1000).coerceAtLeast(1)
}

/** One part of a note: number [n] of [of], from 0. */
@Serializable
class Piece(val n: Int, val of: Int, val data: String)

/**
 * Notes are sent in pieces, each only when the one before the last has
 * arrived. Everything between the two phones goes along one line in order, and
 * on a slow one a whole note would keep the next shot waiting.
 */
class Pieces {
    private val held = ByteArrayOutputStream()
    private var next = 0
    private var of = 0

    /** The note, once its last piece is in. It is handed over once. */
    var whole: ByteArray? = null
        get() = field.also { field = null }
        private set

    /** False for a piece that makes no sense. The first piece of a note always begins afresh. */
    fun take(piece: Piece): Boolean {
        if (piece.n == 0) {
            held.reset()
            next = 0
            of = piece.of
        }
        val data = try {
            Base64.getDecoder().decode(piece.data)
        } catch (_: IllegalArgumentException) {
            null
        }
        val fits = data != null && data.size in 1..SIZE && piece.n == next && piece.of == of && piece.n < of && of <= MOST
        if (!fits) {
            // Whatever is still to come of this one belongs to nothing.
            held.reset()
            next = 0
            of = 0
            return false
        }
        held.write(data)
        next++
        if (next == of) {
            whole = held.toByteArray()
            held.reset()
            next = 0
            of = 0
        }
        return true
    }

    companion object {
        const val SIZE = 6 * 1024
        private const val MOST = (VoiceNote.MAX_BYTES + SIZE - 1) / SIZE

        fun of(sound: ByteArray): List<Piece> {
            val count = (sound.size + SIZE - 1) / SIZE
            return List(count) { n ->
                val part = sound.copyOfRange(n * SIZE, minOf(sound.size, (n + 1) * SIZE))
                Piece(n, count, Base64.getEncoder().encodeToString(part))
            }
        }
    }
}
