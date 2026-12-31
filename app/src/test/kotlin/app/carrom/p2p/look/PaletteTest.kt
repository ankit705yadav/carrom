package app.carrom.p2p.look

import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.pow
import kotlin.math.sqrt

/** The men have to be told apart by everyone, and everything written has to be readable. */
class PaletteTest {
    private fun linear(rgb: Int) = DoubleArray(3) { i ->
        val c = ((rgb shr (16 - 8 * i)) and 255) / 255.0
        if (c <= 0.04045) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
    }

    /** How the eye measures a colour, so that distances mean something. */
    private fun lab(c: DoubleArray): DoubleArray {
        fun f(t: Double) = if (t > 0.008856) Math.cbrt(t) else 7.787 * t + 16.0 / 116
        val x = f((0.4124 * c[0] + 0.3576 * c[1] + 0.1805 * c[2]) / 0.95047)
        val y = f(0.2126 * c[0] + 0.7152 * c[1] + 0.0722 * c[2])
        val z = f((0.0193 * c[0] + 0.1192 * c[1] + 0.9505 * c[2]) / 1.08883)
        return doubleArrayOf(116 * y - 16, 500 * (x - y), 200 * (y - z))
    }

    // Machado, Oliveira and Fernandes (2009), complete loss of one kind of cone.
    private val eyes = mapOf(
        "all three cones" to doubleArrayOf(1.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 1.0),
        "protanopia" to doubleArrayOf(0.152286, 1.052583, -0.204868, 0.114503, 0.786281, 0.099216, -0.003882, -0.048116, 1.051998),
        "deuteranopia" to doubleArrayOf(0.367322, 0.860646, -0.227968, 0.280085, 0.672501, 0.047413, -0.011820, 0.042940, 0.968881),
        "tritanopia" to doubleArrayOf(1.255528, -0.076749, -0.178779, -0.078411, 0.930809, 0.147602, 0.004733, 0.691367, 0.303900),
    )

    private fun apart(a: Int, b: Int, eye: DoubleArray): Double {
        fun seen(rgb: Int) = linear(rgb).let { c -> lab(DoubleArray(3) { r -> (0..2).sumOf { eye[r * 3 + it] * c[it] }.coerceIn(0.0, 1.0) }) }
        val p = seen(a)
        val q = seen(b)
        return sqrt((0..2).sumOf { (p[it] - q[it]) * (p[it] - q[it]) })
    }

    private val men = mapOf("white" to Dye.IVORY, "black" to Dye.CHARCOAL, "the queen" to Dye.LAC, "the striker" to Dye.MARIGOLD)

    @Test
    fun theMenStayApartForEveryone() {
        val names = men.keys.toList()
        for ((eye, matrix) in eyes) for (a in names.indices) for (b in a + 1 until names.size) {
            val d = apart(men.getValue(names[a]), men.getValue(names[b]), matrix)
            assertTrue("${names[a]} and ${names[b]} are ${d.toInt()} apart with $eye", d >= 25)
        }
    }

    @Test
    fun everyManStandsOutFromTheBoard() {
        // White on birch is the closest pair there is. Its shadow and its rings
        // do the rest, but the colours alone must not be the same.
        for ((eye, matrix) in eyes) for ((name, colour) in men) {
            val d = apart(colour, Dye.BIRCH, matrix)
            assertTrue("$name is ${d.toInt()} from the board with $eye", d >= 12)
        }
    }

    private fun contrast(a: Int, b: Int): Double {
        fun light(rgb: Int) = linear(rgb).let { 0.2126 * it[0] + 0.7152 * it[1] + 0.0722 * it[2] }
        val (hi, lo) = listOf(light(a), light(b)).sortedDescending()
        return (hi + 0.05) / (lo + 0.05)
    }

    private fun atLeast(k: Double, what: String, a: Int, b: Int) =
        assertTrue("$what is ${"%.2f".format(contrast(a, b))} to 1", contrast(a, b) >= k)

    /** One colour seen through another, as paint with some of what is under it showing. */
    private fun over(top: Int, under: Int, alpha: Double): Int {
        fun c(shift: Int) = (((top shr shift) and 255) * alpha + ((under shr shift) and 255) * (1 - alpha)).toInt()
        return (c(16) shl 16) or (c(8) shl 8) or c(0)
    }

    @Test
    fun wordsCanBeRead() {
        // On the table, where it is lightest and where it is darkest.
        for (on in listOf(Dye.FELT, Dye.FELT_LIFT, Dye.FELT_DEEP)) {
            atLeast(4.5, "ivory on the table", Dye.IVORY, on)
            atLeast(4.5, "quiet words on the table", Dye.QUIET, on)
            atLeast(4.5, "marigold on the table", Dye.MARIGOLD, on)
        }
        // On lacquer: trays, panels and the plain buttons. A tray whose player is to shoot is lighter.
        for (on in listOf(Dye.PLUM, Dye.PLUM_DEEP, Dye.PLUM_LIFT)) {
            atLeast(4.5, "ivory on lacquer", Dye.IVORY, on)
            atLeast(4.5, "quiet words on lacquer", Dye.QUIET, on)
            atLeast(4.5, "marigold on lacquer", Dye.MARIGOLD, on)
        }
        // What the players say to each other: on slips of birch, and in the hollow the chat lies in.
        for (on in listOf(Dye.BIRCH, over(Dye.BIRCH_SHADE, Dye.BIRCH, 0.6), over(Dye.IVORY, Dye.BIRCH, 0.45))) {
            atLeast(4.5, "words on a slip of birch", Dye.PLUM_DEEP, on)
        }
        for (on in listOf(over(Dye.SHADE, Dye.PLUM_LIFT, 0.50), over(Dye.SHADE, Dye.PLUM_DEEP, 0.78))) {
            atLeast(4.5, "quiet words in the chat", Dye.QUIET, on)
        }
        atLeast(4.5, "words on the main button", Dye.PLUM_DEEP, Dye.MARIGOLD)
        atLeast(4.5, "words on the main button's lit edge", Dye.PLUM_DEEP, over(Dye.IVORY, Dye.MARIGOLD, 0.30))
    }

    @Test
    fun marksCanBeMadeOut() {
        atLeast(3.0, "the lines on the board", Dye.LINE, Dye.BIRCH)
        atLeast(3.0, "the lines on the darker grain", Dye.LINE, Dye.BIRCH_SHADE)
        atLeast(3.0, "the red spots on the board", Dye.LAC, Dye.BIRCH)
        atLeast(3.0, "the frame against the board", Dye.PLUM, Dye.BIRCH)
        atLeast(3.0, "the brass line in the frame", Dye.BRASS, Dye.PLUM_LIFT)
        // The hollow of a tray is the frame's lacquer seen through shadow.
        val hollow = over(Dye.SHADE, Dye.PLUM, 0.64)
        atLeast(3.0, "a white man in a tray", Dye.IVORY, hollow)
        atLeast(3.0, "the edge of a black man in a tray", Dye.CHARCOAL_LIFT, hollow)
        atLeast(3.0, "the queen in a tray", Dye.LAC, hollow)
        atLeast(3.0, "the ring round a queen not yet covered", Dye.MARIGOLD, hollow)
        atLeast(3.0, "the dots on the queen", Dye.IVORY, Dye.LAC)
        atLeast(3.0, "the rings on the striker", Dye.PLUM, Dye.MARIGOLD)
        atLeast(3.0, "the rail of the slider", Dye.BRASS, Dye.FELT)
        atLeast(3.0, "the microphone while it listens", Dye.PLUM_DEEP, Dye.MARIGOLD)
        atLeast(3.0, "the ring round the microphone", Dye.BRASS, Dye.PLUM)
        atLeast(3.0, "the knob of a switch that is on", Dye.PLUM_DEEP, Dye.MARIGOLD)
        atLeast(3.0, "the knob of a switch that is off", Dye.QUIET, Dye.PLUM_DEEP)
        atLeast(3.0, "a switch in its dialog", Dye.MARIGOLD, Dye.PLUM)
        atLeast(3.0, "the loudspeaker on the table", Dye.QUIET, Dye.FELT_LIFT)
        // The hand that shows how, over a table gone dark, whatever lies there.
        for (under in listOf(Dye.FELT, Dye.BIRCH, Dye.PLUM_LIFT)) atLeast(3.0, "the hand in the dark", Dye.IVORY, over(Dye.SHADE, under, 0.74))
    }
}
