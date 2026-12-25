package app.carrom.p2p.look

/**
 * The one list of colours, as plain numbers so that the painters and the tests
 * can use them without Android. The board is the bright thing in the room:
 * pale birch in a plum lacquer frame, on peacock-green felt. Marigold marks
 * whatever the player should act on. Lac red is kept for the queen and for
 * fouls.
 */
object Dye {
    const val FELT = 0x0F3A40
    const val FELT_DEEP = 0x0A2A2F
    const val FELT_LIFT = 0x184A51
    const val BIRCH = 0xEBD6A8
    const val BIRCH_SHADE = 0xD9BE86
    const val PLUM = 0x3A1C2A
    const val PLUM_DEEP = 0x28121C
    const val PLUM_LIFT = 0x55303F
    const val BRASS = 0xC9A24E
    const val MARIGOLD = 0xF2A922
    const val MARIGOLD_DEEP = 0xB8730F
    const val LAC = 0xD6304A
    const val LAC_DEEP = 0x8E1630
    const val IVORY = 0xF7F0E0
    const val IVORY_SHADE = 0xD9CDB2
    const val CHARCOAL = 0x26262C
    /** The edge and the cuts of a black man: light enough to be made out where it lies in a dark tray. */
    const val CHARCOAL_LIFT = 0x74747F
    const val LINE = 0x4A2B3A
    const val QUIET = 0x9DBDBC

    /** What a shadow is made of: the plum of the frame, nearly black. */
    const val SHADE = 0x120609
}
