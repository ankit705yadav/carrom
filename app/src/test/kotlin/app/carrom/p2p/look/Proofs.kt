package app.carrom.p2p.look

import org.junit.Test
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO

/** Writes a picture to app/build/look, to be looked at. */
internal fun keep(p: Picture, name: String) {
    val img = BufferedImage(p.w, p.h, BufferedImage.TYPE_INT_ARGB)
    img.setRGB(0, 0, p.w, p.h, p.pixels, 0, p.w)
    File("build/look").mkdirs()
    ImageIO.write(img, "png", File("build/look/$name.png"))
}

/**
 * Not a check: paints the board and the men as a phone would and leaves the
 * pictures in app/build/look, so that a change to the painters can be seen
 * without installing anything.
 *
 *     ./gradlew :app:testDebugUnitTest --tests '*Proofs*' --rerun
 */
class Proofs {
    @Test
    fun paint() {
        val began = System.nanoTime()
        keep(BoardPainter.paint(1044), "board")
        println("board painted in ${(System.nanoTime() - began) / 1_000_000} ms")
        for (kind in Disc.entries) {
            keep(disc(kind, if (kind == Disc.STRIKER) 52 else 40), "${kind.name.lowercase()}_board")
            keep(disc(kind, 160), "${kind.name.lowercase()}_large")
        }
        keep(shadow(56), "shadow")
        keep(felt(256, 2.6f), "felt")
    }
}
