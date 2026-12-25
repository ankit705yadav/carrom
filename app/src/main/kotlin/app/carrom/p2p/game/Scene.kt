package app.carrom.p2p.game

import carrom.core.rules.GameState
import carrom.core.rules.QUEEN_ON_BOARD
import carrom.core.sim.BLACK
import carrom.core.sim.COIN_COUNT
import carrom.core.sim.NOBODY
import carrom.core.sim.QUEEN
import carrom.core.sim.STRIKER
import carrom.core.sim.WHITE
import carrom.core.sim.ownerOf

/** Somewhere a man can be. */
sealed interface Place {
    /** On the board, in its own centimetres. */
    data class OnBoard(val x: Double, val y: Double) : Place

    /** In a player's tray: whose, and how far along it. The last place is the queen's. */
    data class InTray(val colour: Int, val slot: Int) : Place
}

/**
 * One man on its way from one place to another. With [sinks] it is going down
 * a pocket and gets smaller as it goes; otherwise it is being carried, and
 * rises off the table on the way.
 */
class Flight(val body: Int, val from: Place, val to: Place, val start: Long, val length: Long, val sinks: Boolean) {
    /** From nought, not yet started, to one, arrived. */
    fun progress(now: Long): Float = ((now - start).toFloat() / length).coerceIn(0f, 1f)
    fun over(now: Long): Boolean = now >= start + length
}

/**
 * What is moving on the table apart from the shot itself: men dropping into
 * pockets, going from there to the trays, coming back to the board after a
 * foul, and the striker going back to the line. None of it holds up play. The
 * board is as the rules left it the moment a shot ends, and this only decides
 * what the eye is shown on the way there. With [moving] false, for a phone
 * whose animations are turned off, nothing is ever in flight.
 *
 * Times are in nanoseconds on whatever clock the caller keeps.
 */
class Scene(private val moving: Boolean) {
    val flights = ArrayList<Flight>()

    /** Where each man went down during the shot now being played. */
    private val pockets = arrayOfNulls<Place.OnBoard>(COIN_COUNT + 1)
    private val sunkAt = LongArray(COIN_COUNT + 1)

    private var strikerFrom: Place.OnBoard? = null
    private var strikerStart = 0L

    /** A man has gone into the pocket at ([pocketX], [pocketY]) from ([x], [y]). */
    fun sank(body: Int, x: Double, y: Double, pocketX: Double, pocketY: Double, now: Long) {
        val pocket = Place.OnBoard(pocketX, pocketY)
        pockets[body] = pocket
        sunkAt[body] = now + SINK
        if (moving) flights.add(Flight(body, Place.OnBoard(x, y), pocket, now, SINK, sinks = true))
    }

    /**
     * A shot has come to rest. [before] is the board it was played on and
     * [after] the board the rules made of it; the striker stopped at
     * ([strikerX], [strikerY]) unless it went down.
     */
    fun settled(before: GameState, after: GameState, strikerX: Double, strikerY: Double, now: Long) {
        var order = 0
        fun carry(body: Int, from: Place, to: Place) {
            if (!moving) return
            val start = maxOf(now, sunkAt[body]) + order++ * STAGGER
            flights.add(Flight(body, from, to, start, CARRY, sinks = false))
        }
        for (colour in listOf(WHITE, BLACK)) {
            val mine = (0 until COIN_COUNT).filter { it != QUEEN && ownerOf(it) == colour }
            val down = mine.count { after.pocketed[it] }
            val arrived = mine.filter { after.pocketed[it] && !before.pocketed[it] }
            val returned = mine.filter { !after.pocketed[it] && before.pocketed[it] }
            arrived.forEachIndexed { k, body ->
                carry(body, pockets[body] ?: return@forEachIndexed, Place.InTray(colour, down - arrived.size + k))
            }
            // The places they leave are the ones just past those still filled.
            returned.forEachIndexed { k, body ->
                carry(body, Place.InTray(colour, down + k), Place.OnBoard(after.x[body], after.y[body]))
            }
            // Down and straight back up again: the shot was a foul.
            for (body in mine) {
                if (!after.pocketed[body] && !before.pocketed[body]) {
                    carry(body, pockets[body] ?: continue, Place.OnBoard(after.x[body], after.y[body]))
                }
            }
        }
        val queenFrom = pockets[QUEEN]
        when {
            after.pocketed[QUEEN] && !before.pocketed[QUEEN] ->
                if (queenFrom != null && after.queenOwner != NOBODY) carry(QUEEN, queenFrom, Place.InTray(after.queenOwner, QUEEN_SLOT))
            !after.pocketed[QUEEN] && before.pocketed[QUEEN] ->
                if (before.queenOwner != NOBODY) carry(QUEEN, Place.InTray(before.queenOwner, QUEEN_SLOT), Place.OnBoard(after.x[QUEEN], after.y[QUEEN]))
            !after.pocketed[QUEEN] && queenFrom != null && after.queen == QUEEN_ON_BOARD ->
                carry(QUEEN, queenFrom, Place.OnBoard(after.x[QUEEN], after.y[QUEEN]))
        }
        if (moving && !after.isOver) {
            // Out of the pocket it fell into, or from where it stopped.
            strikerFrom = pockets[STRIKER] ?: Place.OnBoard(strikerX, strikerY)
            strikerStart = maxOf(now, sunkAt[STRIKER])
        }
        pockets.fill(null)
        sunkAt.fill(0L)
    }

    /** Forget everything in the air: the board has been replaced from outside, or a new one begun. */
    fun clear() {
        flights.clear()
        pockets.fill(null)
        sunkAt.fill(0L)
        strikerFrom = null
    }

    /** Drop what has arrived. True while anything is still moving, so the screen knows to keep drawing. */
    fun step(now: Long): Boolean {
        flights.removeAll { it.over(now) }
        if (strikerFrom != null && now >= strikerStart + STRIKER_HOME) strikerFrom = null
        return flights.isNotEmpty() || strikerFrom != null
    }

    /** True while [body] is being carried to the board, and so is not to be drawn lying on it yet. */
    fun carried(body: Int): Boolean = flights.any { it.body == body && !it.sinks && it.to is Place.OnBoard }

    /** True while the man meant for this place in a tray has not reached it. */
    fun awaited(colour: Int, slot: Int): Boolean = flights.any { !it.sinks && it.to == Place.InTray(colour, slot) }

    /** Where the striker last stopped, while it is on its way back to the line; else null. */
    fun strikerLeft(): Place.OnBoard? = strikerFrom

    /** How far the striker has come back, from nought to one. */
    fun strikerHome(now: Long): Float = if (strikerFrom == null) 1f else ((now - strikerStart).toFloat() / STRIKER_HOME).coerceIn(0f, 1f)

    companion object {
        /** The place in a tray kept for the queen. */
        const val QUEEN_SLOT = 9

        const val SINK = 240_000_000L
        const val CARRY = 440_000_000L
        const val STAGGER = 80_000_000L
        const val STRIKER_HOME = 300_000_000L
    }
}
