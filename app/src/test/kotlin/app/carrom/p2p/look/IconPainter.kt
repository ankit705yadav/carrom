package app.carrom.p2p.look

import org.junit.Test
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Paints the app's icon with the same code that paints the game: the queen in
 * the ring at the middle of the board with three white men and three black
 * round her, as they are set out before the first shot. A launcher wants
 * pictures and not code, so this leaves them in app/build/look and
 * scripts/icon.sh puts them where they go.
 */
class IconPainter {
    // 108 dp at the largest density. A launcher may cut away all but the middle 66.
    private val size = 432
    private val dp = size / 108f

    /** Lay [top] over [under] with its middle at ([cx], [cy]). */
    private fun lay(under: IntArray, top: Picture, cx: Float, cy: Float) {
        val left = (cx - top.w / 2f).roundToInt()
        val up = (cy - top.h / 2f).roundToInt()
        for (y in 0 until top.h) for (x in 0 until top.w) {
            val px = left + x
            val py = up + y
            if (px < 0 || py < 0 || px >= size || py >= size) continue
            val s = top.pixels[y * top.w + x]
            val sa = (s ushr 24) / 255f
            if (sa <= 0f) continue
            val d = under[py * size + px]
            val da = (d ushr 24) / 255f
            val a = sa + da * (1 - sa)
            fun mix(shift: Int): Float = (((s shr shift) and 255) / 255f * sa + ((d shr shift) and 255) / 255f * da * (1 - sa)) / a
            under[py * size + px] = pack(mix(16), mix(8), mix(0), a)
        }
    }

    @Test
    fun paint() {
        val man = (9.4f * dp).roundToInt() * 2
        keep(BoardPainter.middle(size, dp * 4.2f, 7.75f), "icon_back")

        val front = IntArray(size * size)
        val c = size / 2f
        val places = listOf(0f to 0f) + List(6) { k ->
            val a = (k * PI / 3 + PI / 6).toFloat()
            cos(a) * (man - 3f) to sin(a) * (man - 3f)
        }
        val shade = shadow((man * 1.30f).roundToInt(), 0.62f)
        for ((x, y) in places) lay(front, shade, c + x + man * 0.06f, c + y + man * 0.08f)
        places.forEachIndexed { k, (x, y) ->
            val kind = when {
                k == 0 -> Disc.QUEEN
                k % 2 == 1 -> Disc.WHITE
                else -> Disc.BLACK
            }
            lay(front, disc(kind, man + 2), c + x, c + y)
        }
        keep(Picture(size, size, front), "icon_front")

        // The two together under a round mask, to see what a launcher will show.
        val whole = BoardPainter.middle(size, dp * 4.2f, 7.75f).pixels.copyOf()
        lay(whole, Picture(size, size, front), c, c)
        val r = 36f * dp
        for (y in 0 until size) for (x in 0 until size) {
            val dx = x + 0.5f - c
            val dy = y + 0.5f - c
            if (dx * dx + dy * dy > r * r) whole[y * size + x] = 0
        }
        keep(Picture(size, size, whole), "icon_seen")
    }
}
