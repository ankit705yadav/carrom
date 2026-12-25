package app.carrom.p2p.audio

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** Nobody can listen in a test, but a sound that clicks, clips or drones can be caught by measuring it. */
class SynthTest {
    private val made = Sound.entries - Sound.HIT

    private fun all(check: (Sound, Int, FloatArray) -> Unit) {
        for (s in made) for (k in 0 until s.kinds) check(s, k, Synth.make(s, k))
    }

    @Test
    fun everySoundIsClean() = all { s, k, w ->
        val name = "$s $k"
        val peak = w.maxOf { abs(it) }
        assertTrue("$name peaks at $peak", peak in 0.2f..0.9f)
        assertTrue("$name leans to one side by ${w.average()}", abs(w.average()) < 0.004)
        assertTrue("$name begins with a click", abs(w[0]) < 0.08f)
        assertTrue("$name is cut off", w.takeLast(60).all { abs(it) < 0.004f })
        assertTrue("$name has something in it that is not a number", w.all { it.isFinite() })
        // Left in app/build/sound, to be listened to.
        File("build/sound").mkdirs()
        File("build/sound/${s.name.lowercase()}-$k.wav").writeBytes(wav(w))
    }

    /** How much of a pitch there is. */
    private fun part(w: FloatArray, hz: Double): Double {
        var re = 0.0
        var im = 0.0
        for (i in w.indices) {
            re += w[i] * cos(2 * PI * hz * i / Synth.RATE)
            im += w[i] * sin(2 * PI * hz * i / Synth.RATE)
        }
        return sqrt(re * re + im * im)
    }

    /** The share of what is heard that lies between two pitches. */
    private fun share(w: FloatArray, from: Double, to: Double): Double {
        fun over(a: Double, b: Double) = generateSequence(a) { it * 1.06 }.takeWhile { it < b }.sumOf { part(w, it).let { p -> p * p } }
        return over(from, to) / over(60.0, 12_000.0)
    }

    @Test
    fun theTuneKeepsToItsScale() {
        val w = Synth.make(Sound.WON, 0)
        val inside = listOf(659.26, 739.99, 880.0, 987.77, 1108.73, 1318.51).minOf { part(w, it) }
        val outside = listOf(622.25, 698.46, 783.99, 830.61, 932.33, 1046.50, 1174.66, 1244.51).maxOf { part(w, it) }
        assertTrue("$inside in the scale, $outside outside it", inside > 2.5 * outside)
        // No two notes of the scale are a half step apart, which is what lets any of them sound together.
        val notes = Synth.SCALE
        for (a in notes) for (b in notes) if (a < b) assertTrue("$a and $b", b / a > 1.10)
    }

    @Test
    fun thingsSoundLikeWhatTheyAre() {
        // The frame is heavy and answers low; a man tipping over the lip of a pocket is small and high.
        val knock = Synth.make(Sound.KNOCK, 0)
        val flick = Synth.make(Sound.FLICK, 0)
        assertTrue("a knock is mostly low: ${share(knock, 100.0, 1500.0)}", share(knock, 100.0, 1500.0) > 0.6)
        assertTrue("a flick is mostly high: ${share(flick, 800.0, 12_000.0)}", share(flick, 800.0, 12_000.0) > 0.6)
        // Short enough that a second one never has to wait for the first.
        assertTrue("a knock lasts ${knock.size * 1000 / Synth.RATE} ms", knock.size < Synth.RATE * 0.35)
        assertTrue("a flick lasts ${flick.size * 1000 / Synth.RATE} ms", flick.size < Synth.RATE * 0.25)
        // A drop is heard at once: it is not allowed to start with silence.
        val drop = Synth.make(Sound.DROP, 0)
        val first = drop.indexOfFirst { abs(it) > 0.05f }
        assertTrue("a drop starts after ${first * 1000 / Synth.RATE} ms", first < Synth.RATE * 0.004)
        // A foul is two knocks, the second lower than the first.
        val foul = Synth.make(Sound.FOUL, 0)
        val second = (0.14 * Synth.RATE).toInt()
        fun middle(w: FloatArray): Double {
            val pitches = generateSequence(120.0) { it * 1.04 }.takeWhile { it < 2000.0 }.toList()
            val parts = pitches.map { part(w, it).let { p -> p * p } }
            return pitches.indices.sumOf { pitches[it] * parts[it] } / parts.sum()
        }
        val before = middle(foul.copyOfRange(0, second))
        val after = middle(foul.copyOfRange(second, foul.size))
        assertTrue("a foul goes from $before Hz to $after Hz", after < before * 0.92)
    }

    @Test
    fun noTwoInARowAreAlike() {
        for (s in made.filter { it.kinds > 1 }) assertFalse("$s", Synth.make(s, 0).contentEquals(Synth.make(s, 1)))
        assertArrayEquals("and each is always the same", Synth.make(Sound.KNOCK, 2), Synth.make(Sound.KNOCK, 2), 0f)
    }

    @Test
    fun aHarderMeetingIsLouder() {
        assertEquals("two men coming to rest together are silent", 0f, Sfx.loudness(2.0), 0f)
        assertTrue("a touch is heard", Sfx.loudness(4.0) in 0.05f..0.2f)
        var last = 0f
        for (speed in 4..200 step 4) {
            val now = Sfx.loudness(speed.toDouble())
            assertTrue("$speed", now >= last && now <= 1f)
            last = now
        }
        assertEquals(1f, Sfx.loudness(400.0), 0f)
        // And felt: a soft shot is a shorter, lighter tick than a hard one.
        assertTrue(Haptics.flickMillis(0f) < Haptics.flickMillis(1f) && Haptics.flickMillis(1f) <= 20)
        assertTrue(Haptics.flickStrength(0f) < Haptics.flickStrength(1f) && Haptics.flickStrength(1f) <= 255)
    }

    @Test
    fun theRecordingsAreThere() {
        for (k in 1..4) {
            val file = File("src/main/res/raw/hit_$k.ogg")
            assertTrue("$file", file.isFile && file.length() in 2_000..20_000)
            assertEquals("an Ogg file", "OggS", String(file.readBytes().copyOf(4)))
        }
        assertEquals("as many as the game takes turns playing", Sound.HIT.kinds, File("src/main/res/raw").list { _, n -> n.startsWith("hit_") }!!.size)
    }
}
