package app.carrom.p2p.game

import carrom.core.rules.GameState
import carrom.core.rules.QUEEN_ON_BOARD
import carrom.core.rules.QUEEN_PENDING
import carrom.core.rules.Rules
import carrom.core.sim.BLACK
import carrom.core.sim.COIN_COUNT
import carrom.core.sim.POCKET_CENTRE
import carrom.core.sim.QUEEN
import carrom.core.sim.STRIKER
import carrom.core.sim.WHITE
import carrom.core.sim.ownerOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SceneTest {
    private val whites = (0 until COIN_COUNT).filter { it != QUEEN && ownerOf(it) == WHITE }
    private val blacks = (0 until COIN_COUNT).filter { it != QUEEN && ownerOf(it) == BLACK }
    private val corner = Place.OnBoard(POCKET_CENTRE, POCKET_CENTRE)
    private val late = 10_000_000_000L

    private fun board(vararg down: Int): GameState = Rules.newMatch(1L).also { for (body in down) it.pocketed[body] = true }

    private fun Scene.sink(body: Int, now: Long = 0L) = sank(body, 30.0, 30.0, POCKET_CENTRE, POCKET_CENTRE, now)

    private fun Scene.carries() = flights.filter { !it.sinks }

    @Test
    fun aPocketedManGoesDownAndThenToTheNextPlaceInItsTray() {
        val scene = Scene(moving = true)
        val before = board(whites[0], whites[1])
        val after = board(whites[0], whites[1], whites[2], blacks[0])
        scene.sink(whites[2])
        scene.sink(blacks[0])
        assertEquals(2, scene.flights.count { it.sinks })
        scene.settled(before, after, 0.0, 0.0, now = 1_000_000_000L)

        val white = scene.carries().single { it.body == whites[2] }
        assertEquals(corner, white.from)
        assertEquals("after the two already there", Place.InTray(WHITE, 2), white.to)
        // An opponent's man counts for them, and lies in their tray.
        assertEquals(Place.InTray(BLACK, 0), scene.carries().single { it.body == blacks[0] }.to)

        assertTrue(scene.awaited(WHITE, 2))
        assertFalse(scene.awaited(WHITE, 1))
        assertTrue(scene.step(1_000_000_000L))
        assertFalse("everything arrives", scene.step(late))
        assertFalse(scene.awaited(WHITE, 2))
    }

    @Test
    fun menThatArriveTogetherTakePlacesInOrderAndDoNotSetOffAtOnce() {
        val scene = Scene(moving = true)
        scene.sink(whites[3])
        scene.sink(whites[5])
        scene.settled(board(whites[0]), board(whites[0], whites[3], whites[5]), 0.0, 0.0, now = late)
        val carries = scene.carries()
        assertEquals(listOf(Place.InTray(WHITE, 1), Place.InTray(WHITE, 2)), carries.map { it.to })
        assertTrue(carries[1].start > carries[0].start)
    }

    @Test
    fun aManWaitsToFinishSinkingBeforeItIsCarried() {
        val scene = Scene(moving = true)
        scene.sink(whites[0], now = 1000L)
        scene.settled(board(), board(whites[0]), 0.0, 0.0, now = 2000L)
        assertEquals(1000L + Scene.SINK, scene.carries().single().start)
    }

    @Test
    fun aFoulBringsMenBackFromThePocketAndFromTheTray() {
        val scene = Scene(moving = true)
        val before = board(whites[0], whites[1])
        // White sank another and the striker with it: that one comes back, and one more from the tray.
        val after = board(whites[0])
        scene.sink(whites[2])
        scene.sink(STRIKER)
        scene.settled(before, after, 0.0, 0.0, now = late)

        val fromPocket = scene.carries().single { it.body == whites[2] }
        assertEquals(corner, fromPocket.from)
        assertEquals(Place.OnBoard(after.x[whites[2]], after.y[whites[2]]), fromPocket.to)
        val penalty = scene.carries().single { it.body == whites[1] }
        assertEquals("the place just past the one still filled", Place.InTray(WHITE, 1), penalty.from)
        assertEquals(Place.OnBoard(after.x[whites[1]], after.y[whites[1]]), penalty.to)

        // Until they land they are not drawn lying on the board.
        assertTrue(scene.carried(whites[1]))
        assertTrue(scene.carried(whites[2]))
        assertFalse(scene.carried(whites[0]))
        scene.step(late * 2)
        assertFalse(scene.carried(whites[1]))
    }

    @Test
    fun theQueenGoesToWhoeverPocketedHerAndBackIfNotCovered() {
        val scene = Scene(moving = true)
        val held = board(QUEEN).also {
            it.queen = QUEEN_PENDING
            it.queenOwner = BLACK
        }
        scene.sink(QUEEN)
        scene.settled(board(), held, 0.0, 0.0, now = late)
        assertEquals(Place.InTray(BLACK, Scene.QUEEN_SLOT), scene.carries().single().to)
        scene.step(late * 2)

        val back = board().also { it.queen = QUEEN_ON_BOARD }
        scene.settled(held, back, 0.0, 0.0, now = late * 2)
        val flight = scene.carries().single()
        assertEquals(Place.InTray(BLACK, Scene.QUEEN_SLOT), flight.from)
        assertEquals(Place.OnBoard(back.x[QUEEN], back.y[QUEEN]), flight.to)
    }

    @Test
    fun theStrikerGoesBackToTheLineFromWhereItStoppedOrThePocketItFellIn() {
        val scene = Scene(moving = true)
        scene.settled(board(), board(), 12.0, -3.0, now = 0L)
        assertEquals(Place.OnBoard(12.0, -3.0), scene.strikerLeft())
        assertEquals(0.5f, scene.strikerHome(Scene.STRIKER_HOME / 2), 0.01f)
        assertFalse(scene.step(Scene.STRIKER_HOME))
        assertNull(scene.strikerLeft())
        assertEquals(1f, scene.strikerHome(late), 0f)

        scene.sink(STRIKER)
        scene.settled(board(), board(), 0.0, 0.0, now = late)
        assertEquals(corner, scene.strikerLeft())
    }

    @Test
    fun nothingMovesOnAPhoneWithAnimationsTurnedOff() {
        val scene = Scene(moving = false)
        scene.sink(whites[0])
        scene.sink(STRIKER)
        scene.settled(board(whites[1]), board(whites[0]), 5.0, 5.0, now = 0L)
        assertTrue(scene.flights.isEmpty())
        assertNull(scene.strikerLeft())
        assertFalse(scene.step(0L))
        assertFalse(scene.carried(whites[1]))
        assertFalse(scene.awaited(WHITE, 0))
    }

    @Test
    fun aReplacedBoardLeavesNothingInTheAir() {
        val scene = Scene(moving = true)
        scene.sink(whites[0])
        scene.settled(board(), board(whites[0]), 1.0, 1.0, now = 0L)
        scene.clear()
        assertFalse(scene.step(0L))
        assertTrue(scene.flights.isEmpty())
    }
}
