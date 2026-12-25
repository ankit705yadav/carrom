package app.carrom.p2p.look

import kotlin.math.PI
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** The four things that lie on a board. */
enum class Disc { WHITE, BLACK, QUEEN, STRIKER }

/**
 * A carrom man, seen from straight above because people look from both sides
 * of the phone: wood turned on a lathe, two rings cut into its face, its edge
 * rounded over, and lacquered. [size] is the picture's width in pixels; the
 * man is a pixel smaller all round.
 *
 * White, black and the queen are told apart by more than colour: white is
 * pale and black is dark for anyone, and the queen alone wears a ring of
 * ivory dots.
 */
fun disc(kind: Disc, size: Int): Picture {
    val radius = size / 2f - 1
    val face = Tint(when (kind) { Disc.WHITE -> Dye.IVORY; Disc.BLACK -> Dye.CHARCOAL; Disc.QUEEN -> Dye.LAC; Disc.STRIKER -> Dye.MARIGOLD })
    val cut = Tint(when (kind) { Disc.WHITE -> Dye.IVORY_SHADE; Disc.BLACK -> Dye.CHARCOAL_LIFT; Disc.QUEEN -> Dye.LAC_DEEP; Disc.STRIKER -> Dye.MARIGOLD_DEEP })
    val ivory = Tint(Dye.IVORY)
    val plum = Tint(Dye.PLUM)
    val striker = kind == Disc.STRIKER
    return shot(size, 3) { px, py, out ->
        val x = px - size / 2f
        val y = py - size / 2f
        val d = sqrt(x * x + y * y)
        val q = d / radius
        if (q > 1f) return@shot false
        val e = 0.012f
        val slope = -(profile(min(1f, q + e), striker) - profile(max(0f, q - e), striker)) / (2 * e)
        val nx = if (d > 0.01f) x / d * slope else 0f
        val ny = if (d > 0.01f) y / d * slope else 0f
        val lathe = 0.022f * sin(q * 90f) + 0.02f * drift(q * 36f, 0f, kind.ordinal)
        var body = face
        if (striker) {
            // Two plum rings and an eye, let in flush.
            val ring = max(band(q, 0.74f, 0.83f), max(band(q, 0.30f, 0.38f), band(q, -1f, 0.11f)))
            body = body.mix(plum, ring)
        } else {
            // Dust and wear gather in the cuts.
            body = body.mix(cut, max(groove(q, 0.30f), groove(q, 0.70f)) * if (kind == Disc.BLACK) 0.6f else 1f)
            // A black man on something dark is known by its edge.
            if (kind == Disc.BLACK) body = body.mix(cut, band(q, 0.90f, 1.02f))
            if (kind == Disc.QUEEN) {
                var dots = band(q, -1f, 0.13f)
                for (k in 0 until 8) {
                    val a = (k * PI / 4).toFloat()
                    val ox = x / radius - 0.52f * kotlin.math.cos(a)
                    val oy = y / radius - 0.52f * sin(a)
                    dots = max(dots, ((0.085f - sqrt(ox * ox + oy * oy)) * radius + 0.5f).coerceIn(0f, 1f))
                }
                body = body.mix(ivory, dots)
            }
        }
        gloss(body, nx, ny, 1f + lathe, if (striker) 0.9f else if (kind == Disc.BLACK) 0.8f else 0.6f, out)
        true
    }
}

/** Height by distance from the middle, as the chisel left it, in radii. */
private fun profile(q: Float, striker: Boolean): Float = when {
    striker -> if (q < 0.90f) 0.34f - 0.05f * q * q else 0.30f * sqrt(max(0f, 1 - ((q - 0.90f) / 0.10f).let { it * it }))
    q < 0.26f -> 0.30f
    q < 0.34f -> 0.30f - 0.06f * bump((q - 0.26f) / 0.08f)
    q < 0.66f -> 0.30f
    q < 0.74f -> 0.30f - 0.06f * bump((q - 0.66f) / 0.08f)
    q < 0.90f -> 0.30f
    else -> 0.30f * sqrt(max(0f, 1 - ((q - 0.90f) / 0.10f).let { it * it }))
}

private fun bump(t: Float): Float = if (t <= 0f || t >= 1f) 0f else sin(t * PI.toFloat())

/** How far into the cut that is centred on [at]. */
private fun groove(q: Float, at: Float): Float = bump((q - at + 0.04f) / 0.08f)

/** One inside a ring from [from] to [to] radii, soft at the edges. */
private fun band(q: Float, from: Float, to: Float): Float = (min(q - from, to - q) / 0.025f + 0.5f).coerceIn(0f, 1f)

/** The shadow a man throws on the board: round, soft, and darkest under it. */
fun shadow(size: Int, strength: Float = 0.55f): Picture = Picture(size, size, IntArray(size * size) { i ->
    val x = i % size + 0.5f - size / 2f
    val y = i / size + 0.5f - size / 2f
    val d = sqrt(x * x + y * y) / (size / 2f)
    (((1 - ease((d - 0.62f) / 0.38f)) * 255 * strength).toInt() shl 24) or Dye.SHADE
})

/**
 * The table: peacock felt. A tile [size] pixels across that meets itself on
 * every side; [nap] is the length of a fibre in pixels.
 */
fun felt(size: Int, nap: Float): Picture {
    val base = Tint(Dye.FELT)
    val out = IntArray(size * size)
    val coarse = max(2, (size / (nap * 9f)).toInt())
    val fine = max(4, (size / (nap * 1.6f)).toInt())
    rows(0, size) { y ->
        for (x in 0 until size) {
            val fx = x.toFloat() / size
            val fy = y.toFloat() / size
            // Matted fibres lying every way, and the cloth a little uneven under them.
            val fibre = driftTiled(fx * fine, fy * fine * 1.7f, fine, 21) * 0.5f + driftTiled(fx * fine * 1.9f, fy * fine, fine * 2, 22) * 0.5f
            val pool = driftTiled(fx * coarse, fy * coarse, coarse, 23)
            val light = 1f + 0.085f * fibre + 0.05f * pool + 0.035f * grain(x, y, 24)
            out[y * size + x] = pack(base.r * light, base.g * light, base.b * light, 1f)
        }
    }
    return Picture(size, size, out)
}
