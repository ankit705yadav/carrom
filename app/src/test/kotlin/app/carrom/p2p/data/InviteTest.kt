package app.carrom.p2p.data

import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InviteTest {
    private val ticket = "endpoint" + "abu5jp2gbn5isajhnlldby5xoj3tx7qstuziybs6bn7sx2gvtp5jkaiaenuhi5dqom5c6l3von3tcljrfzzgk3dbpexg4mbonfzg62bonruw42zof4"

    @Test
    fun anInviteIsFoundInWhateverIsPasted() {
        for (text in listOf(ticket, " $ticket\n", Invite.link(ticket), Invite.message(ticket), "carrom://join/$ticket", "Ankit: ${Invite.link(ticket)} see you", Invite.link(ticket).uppercase())) {
            assertEquals(text, ticket, Invite.looksLike(text))
        }
        for (text in listOf(null, "", "hello", Invite.PAGE, "endpointabc", "${Invite.PAGE}#endpoint")) assertNull(Invite.looksLike(text))
    }

    /** Word for word what 0.6.0 and older look for in what they are given to paste. */
    @Test
    fun olderAppsCanPasteTheNewMessage() {
        val old = Regex("endpoint[a-z2-7]{40,}")
        assertEquals(ticket, old.find(Invite.message(ticket).lowercase())?.value)
    }

    /** What comes after the # stays in the browser. */
    @Test
    fun theSiteIsNotToldTheInvite() {
        val link = java.net.URI(Invite.link(ticket))
        assertEquals(ticket, link.rawFragment)
        assertEquals("/carrom/", link.rawPath)
        assertNull(link.rawQuery)
    }

    @Test
    fun aCameraReadsTheCode() {
        val link = Invite.link(ticket)
        val code = QrCode(link)
        // From the smallest it is shown at to the largest.
        for (field in listOf(3, 5, 16)) {
            val wide = (code.size + 2 * QrCode.MARGIN) * field
            val pixels = IntArray(wide * wide) { i ->
                val x = (i % wide) / field - QrCode.MARGIN
                val y = (i / wide) / field - QrCode.MARGIN
                if (x in 0 until code.size && y in 0 until code.size && code.isDark(x, y)) 0x2A0F24 else 0xFFFFFF
            }
            val seen = QRCodeReader().decode(BinaryBitmap(HybridBinarizer(RGBLuminanceSource(wide, wide, pixels))), mapOf(DecodeHintType.TRY_HARDER to true))
            assertEquals(link, seen.text)
        }
        assertTrue("small enough to be read across a table: ${code.size}", code.size <= 57)
        assertFalse(code.isDark(7, 7))
    }
}
