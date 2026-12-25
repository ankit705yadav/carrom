package app.carrom.p2p.look

import android.graphics.Bitmap
import android.util.LruCache
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.platform.LocalDensity
import carrom.core.sim.COIN_RADIUS
import carrom.core.sim.QUEEN
import carrom.core.sim.STRIKER
import carrom.core.sim.STRIKER_RADIUS
import carrom.core.sim.WHITE
import carrom.core.sim.ownerOf
import kotlin.math.ceil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

fun Picture.toImage(): ImageBitmap =
    Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888).also { it.prepareToDraw() }.asImageBitmap()

/** The loose things that lie on a board drawn at [unit] pixels to the centimetre. */
class Kit(val unit: Float) {
    private fun man(kind: Disc, radius: Double) = disc(kind, ceil(2 * radius * unit).toInt() + 2).toImage()

    val white = man(Disc.WHITE, COIN_RADIUS)
    val black = man(Disc.BLACK, COIN_RADIUS)
    val queen = man(Disc.QUEEN, COIN_RADIUS)
    val striker = man(Disc.STRIKER, STRIKER_RADIUS)
    val shadow = shadow(ceil(2 * COIN_RADIUS * unit * SHADOW).toInt()).toImage()
    val strikerShadow = shadow(ceil(2 * STRIKER_RADIUS * unit * SHADOW).toInt()).toImage()

    /** A man's radius in pixels. */
    val coin = (COIN_RADIUS * unit).toFloat()

    fun of(body: Int): ImageBitmap = when {
        body == STRIKER -> striker
        body == QUEEN -> queen
        ownerOf(body) == WHITE -> white
        else -> black
    }

    fun shadowOf(body: Int): ImageBitmap = if (body == STRIKER) strikerShadow else shadow

    companion object {
        /** How much wider than the man its shadow is. */
        const val SHADOW = 1.30f
    }
}

/**
 * Draw a man with the middle of it at [at], its shadow first. The lamp is up
 * and to the left, so the shadow falls down and to the right, further the
 * higher the man is [lifted] off the table.
 */
fun DrawScope.man(kit: Kit, body: Int, at: Offset, scale: Float = 1f, alpha: Float = 1f, lifted: Float = 0f) {
    val image = kit.of(body)
    val shade = kit.shadowOf(body)
    val r = image.width / 2f * scale
    stamp(shade, at + Offset(r * (0.10f + 0.5f * lifted), r * (0.14f + 0.6f * lifted)), scale * (1f + 0.25f * lifted), alpha * (1f - 0.45f * lifted))
    stamp(image, at, scale, alpha)
}

/** Draw [image] with its middle at [at]. */
fun DrawScope.stamp(image: ImageBitmap, at: Offset, scale: Float = 1f, alpha: Float = 1f) {
    if (scale == 1f) {
        drawImage(image, at - Offset(image.width / 2f, image.height / 2f), alpha = alpha)
    } else {
        withTransform({
            translate(at.x, at.y)
            scale(scale, scale, Offset.Zero)
        }) { drawImage(image, Offset(-image.width / 2f, -image.height / 2f), alpha = alpha) }
    }
}

/**
 * Where pictures are made: away from the main thread, one at a time, and kept
 * while they are likely to be wanted again.
 */
object Studio {
    private val boards = LruCache<Int, ImageBitmap>(3)
    private val kits = LruCache<Float, Kit>(5)
    private val tiles = LruCache<Float, ImageBitmap>(2)
    private val bench = Mutex()

    private suspend fun <K : Any, V : Any> make(cache: LruCache<K, V>, key: K, how: () -> V): V =
        cache.get(key) ?: withContext(Dispatchers.Default) {
            bench.withLock { cache.get(key) ?: how().also { cache.put(key, it) } }
        }

    /** The board with nothing on it, [side] pixels across. */
    suspend fun board(side: Int): ImageBitmap = make(boards, side) { BoardPainter.paint(side).toImage() }

    /**
     * A board that is already painted: this size if there is one, else any
     * other, to be shown stretched for the moment the right one takes.
     */
    fun boardAtOnce(side: Int): ImageBitmap? = boards.get(side) ?: boards.snapshot().values.maxByOrNull { it.width }

    suspend fun kit(unit: Float): Kit = make(kits, unit) { Kit(unit) }

    /** The table, [scale] pixels to a dp. */
    suspend fun felt(scale: Float): ImageBitmap = make(tiles, scale) { felt(256, 1.1f * scale).toImage() }
}

@Composable
fun rememberBoard(side: Int): State<ImageBitmap?> =
    produceState(if (side > 0) Studio.boardAtOnce(side) else null, side) { value = if (side > 0) Studio.board(side) else null }

@Composable
fun rememberKit(unit: Float): State<Kit?> = produceState<Kit?>(null, unit) { value = if (unit > 0f) Studio.kit(unit) else null }

@Composable
fun rememberFelt(): State<ImageBitmap?> {
    val scale = LocalDensity.current.density
    return produceState<ImageBitmap?>(null, scale) { value = Studio.felt(scale) }
}
