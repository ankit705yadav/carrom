package app.carrom.p2p.look

import java.util.stream.IntStream
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** A finished picture: Android colours, one int a pixel, not premultiplied. */
class Picture(val w: Int, val h: Int, val pixels: IntArray)

/** A colour as three numbers from 0 to 1, for arithmetic. */
class Tint(val r: Float, val g: Float, val b: Float) {
    constructor(rgb: Int) : this(((rgb shr 16) and 255) / 255f, ((rgb shr 8) and 255) / 255f, (rgb and 255) / 255f)

    fun mix(o: Tint, t: Float) = Tint(r + (o.r - r) * t, g + (o.g - g) * t, b + (o.b - b) * t)
    fun times(k: Float) = Tint(r * k, g * k, b * k)
}

/**
 * Smooth noise over the plane, from -1 to 1, with features about one unit
 * across. The same on every phone: nothing here may depend on the device.
 */
fun drift(x: Float, y: Float, seed: Int): Float {
    val xi = floor(x).toInt()
    val yi = floor(y).toInt()
    val fx = x - xi
    val fy = y - yi
    val u = fx * fx * (3 - 2 * fx)
    val v = fy * fy * (3 - 2 * fy)
    val a = grain(xi, yi, seed)
    val b = grain(xi + 1, yi, seed)
    val c = grain(xi, yi + 1, seed)
    val d = grain(xi + 1, yi + 1, seed)
    return (a + (b - a) * u) + ((c + (d - c) * u) - (a + (b - a) * u)) * v
}

/** The same, repeating every [period] units each way, for a tile that meets itself. */
fun driftTiled(x: Float, y: Float, period: Int, seed: Int): Float {
    val xi = floor(x).toInt()
    val yi = floor(y).toInt()
    val fx = x - xi
    val fy = y - yi
    val u = fx * fx * (3 - 2 * fx)
    val v = fy * fy * (3 - 2 * fy)
    val x0 = Math.floorMod(xi, period)
    val y0 = Math.floorMod(yi, period)
    val x1 = (x0 + 1) % period
    val y1 = (y0 + 1) % period
    val a = grain(x0, y0, seed)
    val b = grain(x1, y0, seed)
    val c = grain(x0, y1, seed)
    val d = grain(x1, y1, seed)
    return (a + (b - a) * u) + ((c + (d - c) * u) - (a + (b - a) * u)) * v
}

/** A number from -1 to 1 for each whole point, with nothing in common between neighbours. */
fun grain(x: Int, y: Int, seed: Int): Float {
    var h = x * 374761393 + y * 668265263 + seed * 1274126177
    h = (h xor (h ushr 13)) * 1274126177
    return ((h xor (h ushr 16)) and 0xffff) / 32767.5f - 1f
}

fun ease(t: Float): Float = t.coerceIn(0f, 1f).let { it * it * (3 - 2 * it) }

/** A quarter of a circle: steep at nought, level at one. The edge a router leaves. */
fun quarter(t: Float): Float = t.coerceIn(0f, 1f).let { sqrt(it * (2 - it)) }

/** Distance from the edge of a box with rounded corners, negative inside. */
fun box(x: Float, y: Float, halfW: Float, halfH: Float, radius: Float): Float {
    val qx = abs(x) - halfW + radius
    val qy = abs(y) - halfH + radius
    val ox = max(qx, 0f)
    val oy = max(qy, 0f)
    return sqrt(ox * ox + oy * oy) + min(max(qx, qy), 0f) - radius
}

/** Distance from the line between two points. */
fun toLine(x: Float, y: Float, ax: Float, ay: Float, bx: Float, by: Float): Float {
    val dx = bx - ax
    val dy = by - ay
    val len = dx * dx + dy * dy
    val t = if (len <= 0f) 0f else (((x - ax) * dx + (y - ay) * dy) / len).coerceIn(0f, 1f)
    val px = x - ax - dx * t
    val py = y - ay - dy * t
    return sqrt(px * px + py * py)
}

/** Do something for every row, on as many cores as there are. Rows must not depend on each other. */
fun rows(from: Int, to: Int, work: (Int) -> Unit) {
    if (to - from < 24) for (y in from until to) work(y) else IntStream.range(from, to).parallel().forEach(work)
}

fun pack(r: Float, g: Float, b: Float, a: Float): Int {
    fun c(v: Float) = (v.coerceIn(0f, 1f) * 255f + 0.5f).toInt()
    return (c(a) shl 24) or (c(r) shl 16) or (c(g) shl 8) or c(b)
}

/** What one touch of the brush leaves on one pixel. Filled in by the painter, pixel by pixel. */
class Dab {
    /** How much of the pixel is inside the shape. Nought leaves it alone. */
    @JvmField var cover = 0f
    @JvmField var r = 0f
    @JvmField var g = 0f
    @JvmField var b = 0f

    /** How much of the colour takes: under one, what was there shows through, as it does through ink. */
    @JvmField var take = 1f

    /** The height to bring the pixel to, in pixels above the playing surface. Not a number leaves it where it is. */
    @JvmField var height = Float.NaN

    /** Added to the height: a groove is negative. */
    @JvmField var dig = 0f

    /** How much it shines. Not a number leaves it as it is. */
    @JvmField var shine = Float.NaN

    /** What is there already. */
    @JvmField var wasR = 0f
    @JvmField var wasG = 0f
    @JvmField var wasB = 0f

    fun colour(t: Tint, tone: Float = 1f) {
        r = t.r * tone
        g = t.g * tone
        b = t.b * tone
    }

    fun clear() {
        cover = 0f
        take = 1f
        height = Float.NaN
        dig = 0f
        shine = Float.NaN
    }
}

/**
 * Something being made out of wood and lacquer. Every pixel has a colour, a
 * height and a shine; at the end [lit] puts the one lamp over it, up and to
 * the left, and it is the slopes, the shadows and the glint that make it look
 * solid. Nothing is painted to look raised.
 *
 * Plain Kotlin with no Android in it, so it runs in tests and comes out the
 * same on every phone.
 */
class Surface(val w: Int, val h: Int) {
    val r = FloatArray(w * h)
    val g = FloatArray(w * h)
    val b = FloatArray(w * h)

    /** Height in pixels. */
    val z = FloatArray(w * h)

    /** How much is there at all: nought is bare table. */
    val a = FloatArray(w * h)
    val sheen = FloatArray(w * h)

    /** The table everything stands on. */
    fun table(height: Float) = z.fill(height)

    /**
     * Go over every pixel in a rectangle and let [what] say what is there. It
     * is handed the middle of the pixel and fills in a [Dab].
     */
    inline fun paint(x0: Float, y0: Float, x1: Float, y1: Float, crossinline what: Dab.(Float, Float) -> Unit) {
        val left = max(0, floor(x0).toInt())
        val right = min(w, ceil(x1).toInt())
        rows(max(0, floor(y0).toInt()), min(h, ceil(y1).toInt())) { y ->
            val dab = Dab()
            for (x in left until right) {
                val i = y * w + x
                dab.clear()
                dab.wasR = r[i]
                dab.wasG = g[i]
                dab.wasB = b[i]
                dab.what(x + 0.5f, y + 0.5f)
                val c = dab.cover.coerceIn(0f, 1f)
                if (c <= 0f) continue
                val k = c * dab.take
                r[i] += (dab.r - r[i]) * k
                g[i] += (dab.g - g[i]) * k
                b[i] += (dab.b - b[i]) * k
                if (!dab.height.isNaN()) z[i] += (dab.height - z[i]) * c
                z[i] += dab.dig * c
                if (!dab.shine.isNaN()) sheen[i] += (dab.shine - sheen[i]) * c
                if (c > a[i]) a[i] = c
            }
        }
    }

    /**
     * The finished picture. Whatever stands taller towards the lamp is in the
     * way of it, and throws its shadow on what is lower, the bare table
     * included. [fall] is how much dimmer the far corner is than the one
     * under the lamp.
     */
    fun lit(fall: Float = 0.05f, shadow: Float = 0.44f): IntArray {
        val out = IntArray(w * h)
        var low = Float.MAX_VALUE
        var high = -Float.MAX_VALUE
        for (v in z) {
            if (v < low) low = v
            if (v > high) high = v
        }
        // A shadow is as long as the thing is tall, and a little more.
        val step = max(1f, (high - low) / DROP / STEPS)
        rows(0, h) { y ->
            for (x in 0 until w) {
                val i = y * w + x
                val sx = (z[i + if (x + 1 < w) 1 else 0] - z[i - if (x > 0) 1 else 0]) * 0.5f
                val sy = (z[if (y + 1 < h) i + w else i] - z[if (y > 0) i - w else i]) * 0.5f
                val inv = 1f / sqrt(sx * sx + sy * sy + 1f)
                val facing = (sx * LX + sy * LY + LZ) * inv
                var dark = 0f
                val here = z[i]
                var k = 1
                while (k <= STEPS) {
                    val qx = (x - k * step * 0.70f).toInt()
                    val qy = (y - k * step * 0.72f).toInt()
                    if (qx < 0 || qy < 0) break
                    val rise = z[qy * w + qx] - here - k * step * DROP
                    if (rise > 0) dark = max(dark, min(1f, rise / (step * 1.4f)) * (1f - 0.5f * k / STEPS))
                    k++
                }
                val place = 1f + fall * (1f - (x + y) * 2f / (w + h))
                val light = (0.34f + 0.66f * (facing / LZ).coerceIn(0f, 1.9f)) * (1f - shadow * dark) * place
                var gloss = 0f
                if (sheen[i] > 0f) {
                    val half = max(0f, (sx * HX + sy * HY + HZ) * inv)
                    var p = half * half
                    p *= p
                    val soft = p * p * p // the twelfth power: the lamp spread wide
                    p = soft * soft
                    gloss = sheen[i] * (0.16f * soft + 0.50f * p * p) * (1 - dark)
                }
                val cover = a[i]
                val ground = (1 - cover) * min(0.60f, dark * 0.62f)
                val alpha = cover + ground
                if (alpha <= 0.004f) continue
                val part = cover / alpha
                out[i] = pack((r[i] * light + gloss) * part, (g[i] * light + gloss) * part, (b[i] * light + gloss) * part, alpha)
            }
        }
        return out
    }

    private companion object {
        // Towards the lamp, and halfway between it and the eye.
        const val LX = 0.50f
        const val LY = 0.56f
        const val LZ = 0.66f
        const val HX = 0.275f
        const val HY = 0.308f
        const val HZ = 0.911f

        /** How far a shadow falls for each pixel it runs along the table. */
        const val DROP = 0.62f
        const val STEPS = 18
    }
}

/**
 * Photograph something pixel by pixel, looking [fine] by [fine] times at each.
 * [look] is handed a place and an array to put red, green, blue and how much
 * is there into, and says whether there is anything at all.
 */
inline fun shot(size: Int, fine: Int, crossinline look: (Float, Float, FloatArray) -> Boolean): Picture {
    val out = IntArray(size * size)
    rows(0, size) { y ->
        val c = FloatArray(4)
        for (x in 0 until size) {
            var r = 0f
            var g = 0f
            var b = 0f
            var a = 0f
            for (j in 0 until fine) for (i in 0 until fine) {
                if (!look(x + (i + 0.5f) / fine, y + (j + 0.5f) / fine, c)) continue
                r += c[0].coerceIn(0f, 1f) * c[3]
                g += c[1].coerceIn(0f, 1f) * c[3]
                b += c[2].coerceIn(0f, 1f) * c[3]
                a += c[3]
            }
            if (a > 0f) out[y * size + x] = pack(r / a, g / a, b / a, a / (fine * fine))
        }
    }
    return Picture(size, size, out)
}

/** The lamp on lacquer: soft over the whole of it, with one small bright window. [nx] and [ny] say which way the surface leans. */
fun gloss(c: Tint, nx: Float, ny: Float, tone: Float, shine: Float, into: FloatArray) {
    val inv = 1f / sqrt(nx * nx + ny * ny + 1f)
    val facing = (-nx * 0.50f - ny * 0.56f + 0.66f) * inv
    val light = (0.40f + 0.60f * (facing / 0.66f)).coerceIn(0.25f, 1.45f) * tone
    val half = max(0f, (-nx * 0.275f - ny * 0.308f + 0.911f) * inv)
    var s = half * half
    s *= s
    s *= s
    val soft = s
    s *= s
    s *= s
    val g = shine * (0.10f * soft * soft * soft + 0.62f * s * s * s)
    into[0] = c.r * light + g
    into[1] = c.g * light + g
    into[2] = c.b * light + g
    into[3] = 1f
}
