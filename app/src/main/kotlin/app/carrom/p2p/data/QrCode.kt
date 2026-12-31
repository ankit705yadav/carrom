package app.carrom.p2p.data

import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.google.zxing.qrcode.encoder.Encoder

/** A square of [size] by [size] fields that any phone's camera reads as [text]. */
class QrCode(val text: String) {
    // Medium correction: about a seventh of it may be lost to a reflection and it still reads.
    private val fields = Encoder.encode(text, ErrorCorrectionLevel.M).matrix
    val size: Int = fields.width

    fun isDark(x: Int, y: Int): Boolean = fields.get(x, y).toInt() == 1

    companion object {
        /** Empty fields a reader needs to see all round. */
        const val MARGIN = 4
    }
}
