package carrom.core

import carrom.core.rules.GameState
import carrom.core.rules.QUEEN_COVERED
import carrom.core.rules.QUEEN_ON_BOARD
import carrom.core.rules.QUEEN_PENDING
import carrom.core.rules.QueenEvent
import carrom.core.rules.Rules
import carrom.core.rules.SEAT_GUEST
import carrom.core.rules.SEAT_HOST
import carrom.core.rules.ShotSummary
import carrom.core.sim.BLACK
import carrom.core.sim.COIN_COUNT
import carrom.core.sim.COIN_RADIUS
import carrom.core.sim.MAX_SHOT_SPEED
import carrom.core.sim.NOBODY
import carrom.core.sim.QUEEN
import carrom.core.sim.STRIKER
import carrom.core.sim.WHITE
import carrom.core.sim.World
import carrom.core.sim.baselineY
import carrom.core.sim.ownerOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RulesTest {

    // White coins are 0..8, black 9..17.
    private val w0 = 0
    private val w1 = 1
    private val b0 = 9

    /** Resolve a shot by whoever is to move in which exactly [bodies] went down. */
    private fun shot(state: GameState, vararg bodies: Int): ShotSummary {
        val world = World()
        world.load(state.x, state.y, state.pocketed)
        world.launch(state.toMove, 0.0, 0.0, 0.0)
        for (b in bodies) world.pocketNow(b)
        return Rules.resolve(state, world)
    }

    /** Mark coins as already down before the shot under test. */
    private fun GameState.sink(vararg coins: Int) {
        for (c in coins) {
            pocketed[c] = true
            x[c] = 0.0
            y[c] = 0.0
        }
    }

    private fun GameState.assertNoOverlaps() {
        for (i in 0 until COIN_COUNT) {
            if (pocketed[i]) continue
            for (j in i + 1 until COIN_COUNT) {
                if (pocketed[j]) continue
                val dx = x[i] - x[j]
                val dy = y[i] - y[j]
                assertTrue("coins $i and $j overlap", dx * dx + dy * dy >= 4.0 * COIN_RADIUS * COIN_RADIUS)
            }
        }
    }

    @Test
    fun openingRackHasNineOfEachAndTheQueenInTheMiddle() {
        val s = Rules.newMatch(1L)
        assertEquals(9, s.onBoard(WHITE))
        assertEquals(9, s.onBoard(BLACK))
        assertEquals(0.0, s.x[QUEEN], 0.0)
        assertEquals(0.0, s.y[QUEEN], 0.0)
        assertEquals(WHITE, s.toMove)
        s.assertNoOverlaps()
    }

    @Test
    fun pocketingYourOwnCoinKeepsTheTurn() {
        val s = Rules.newMatch(1L)
        val r = shot(s, w0)
        assertTrue(s.pocketed[w0])
        assertEquals(WHITE, s.toMove)
        assertTrue(r.keptTurn)
        assertEquals(1, s.turn)
    }

    @Test
    fun pocketingNothingPassesTheTurn() {
        val s = Rules.newMatch(1L)
        val r = shot(s)
        assertEquals(BLACK, s.toMove)
        assertFalse(r.keptTurn)
    }

    @Test
    fun anOpponentsCoinStaysDownAndTheTurnPasses() {
        val s = Rules.newMatch(1L)
        shot(s, b0)
        assertTrue(s.pocketed[b0])
        assertEquals(8, s.onBoard(BLACK))
        assertEquals(BLACK, s.toMove)
    }

    @Test
    fun queenWithAnOwnCoinOnTheSameShotIsCovered() {
        val s = Rules.newMatch(1L)
        val r = shot(s, QUEEN, w0)
        assertEquals(QUEEN_COVERED, s.queen)
        assertEquals(WHITE, s.queenOwner)
        assertEquals(QueenEvent.COVERED, r.queen)
        assertEquals(WHITE, s.toMove)
    }

    @Test
    fun queenAloneGivesACoverShotAndIsCoveredByTheNextOwnCoin() {
        val s = Rules.newMatch(1L)
        val first = shot(s, QUEEN)
        assertEquals(QUEEN_PENDING, s.queen)
        assertEquals(QueenEvent.POCKETED, first.queen)
        assertEquals("the shooter gets the cover shot", WHITE, s.toMove)

        val second = shot(s, w0)
        assertEquals(QUEEN_COVERED, s.queen)
        assertEquals(WHITE, s.queenOwner)
        assertEquals(QueenEvent.COVERED, second.queen)
        assertTrue(s.pocketed[QUEEN])
    }

    @Test
    fun queenNotCoveredGoesBackToTheCentre() {
        val s = Rules.newMatch(1L)
        shot(s, QUEEN)
        val r = shot(s)
        assertEquals(QUEEN_ON_BOARD, s.queen)
        assertEquals(NOBODY, s.queenOwner)
        assertEquals(QueenEvent.RETURNED, r.queen)
        assertFalse(s.pocketed[QUEEN])
        assertEquals(BLACK, s.toMove)
        s.assertNoOverlaps()
    }

    @Test
    fun strikerFoulGivesBackACoinThatWasAlreadyDown() {
        val s = Rules.newMatch(1L)
        shot(s, w0)
        assertEquals(8, s.onBoard(WHITE))
        val r = shot(s, STRIKER)
        assertTrue(r.foul)
        assertEquals(9, s.onBoard(WHITE))
        assertEquals(0, s.due[WHITE])
        assertEquals(BLACK, s.toMove)
        s.assertNoOverlaps()
    }

    @Test
    fun strikerFoulWithNothingDownIsOwedAndPaidFromTheNextCoin() {
        val s = Rules.newMatch(1L)
        shot(s, STRIKER)
        assertEquals(1, s.due[WHITE])
        assertEquals(9, s.onBoard(WHITE))
        assertEquals(BLACK, s.toMove)

        shot(s) // black misses
        val r = shot(s, w0)
        assertEquals("the debt is paid with the coin just pocketed", 0, s.due[WHITE])
        assertEquals(9, s.onBoard(WHITE))
        assertTrue("pocketing still earns another shot", r.keptTurn)
    }

    @Test
    fun strikerFoulAlsoReturnsCoinsPocketedOnThatShot() {
        val s = Rules.newMatch(1L)
        shot(s, w0)
        shot(s, w1, STRIKER)
        assertEquals("the coin from the foul shot and one penalty coin are both back", 9, s.onBoard(WHITE))
        assertEquals(BLACK, s.toMove)
    }

    @Test
    fun strikerFoulOnTheCoverShotReturnsTheQueen() {
        val s = Rules.newMatch(1L)
        shot(s, w0)
        shot(s, QUEEN)
        val r = shot(s, w1, STRIKER)
        assertEquals(QUEEN_ON_BOARD, s.queen)
        assertFalse(s.pocketed[QUEEN])
        assertEquals(QueenEvent.RETURNED, r.queen)
    }

    @Test
    fun lastCoinWithTheQueenOnTheBoardIsAFoul() {
        val s = Rules.newMatch(1L)
        s.sink(1, 2, 3, 4, 5, 6, 7, 8)
        val r = shot(s, w0)
        assertTrue(r.lastCoinFoul)
        assertEquals("that coin and one penalty coin come back", 2, s.onBoard(WHITE))
        assertEquals(NOBODY, s.winner)
        assertEquals(BLACK, s.toMove)
        s.assertNoOverlaps()
    }

    @Test
    fun lastCoinAndQueenTogetherWinTheBoard() {
        val s = Rules.newMatch(1L)
        s.sink(1, 2, 3, 4, 5, 6, 7, 8)
        val r = shot(s, QUEEN, w0)
        assertEquals(WHITE, s.winner)
        assertEquals("nine black coins left plus three for the queen", 12, r.points)
    }

    @Test
    fun clearingYourCoinsWithTheQueenCoveredWinsAndScores() {
        val s = Rules.newMatch(1L)
        s.sink(1, 2, 3, 4, 5, 6, 7, 8)
        s.sink(9, 10, 11, 12)
        s.sink(QUEEN)
        s.queen = QUEEN_COVERED
        s.queenOwner = BLACK
        val r = shot(s, w0)
        assertEquals(WHITE, s.winner)
        assertTrue(s.isOver)
        assertEquals("five black coins left, and the queen was black's", 5, r.points)
        assertEquals(5, s.lastPoints)
        assertEquals(5, s.points[SEAT_HOST])
        assertEquals(0, s.points[SEAT_GUEST])
    }

    @Test
    fun winnerWhoCoveredTheQueenGetsThreeMore() {
        val s = Rules.newMatch(1L)
        s.sink(1, 2, 3, 4, 5, 6, 7, 8)
        s.sink(9, 10)
        s.sink(QUEEN)
        s.queen = QUEEN_COVERED
        s.queenOwner = WHITE
        val r = shot(s, w0)
        assertEquals(7 + Rules.QUEEN_POINTS, r.points)
    }

    @Test
    fun pocketingTheOpponentsLastCoinWithTheQueenCoveredLosesTheBoard() {
        val s = Rules.newMatch(1L)
        s.sink(10, 11, 12, 13, 14, 15, 16, 17)
        s.sink(QUEEN)
        s.queen = QUEEN_COVERED
        s.queenOwner = WHITE
        shot(s, b0)
        assertEquals(BLACK, s.winner)
    }

    @Test
    fun pocketingTheOpponentsLastCoinWithTheQueenOnTheBoardPutsItBack() {
        val s = Rules.newMatch(1L)
        s.sink(10, 11, 12, 13, 14, 15, 16, 17)
        shot(s, b0)
        assertEquals(NOBODY, s.winner)
        assertEquals(1, s.onBoard(BLACK))
        assertEquals(BLACK, s.toMove)
    }

    @Test
    fun returnedCoinsAvoidCoinsAlreadyAtTheCentre() {
        val s = Rules.newMatch(1L)
        // The queen sits on the centre spot; white owes a coin back after a foul.
        shot(s, w0)
        shot(s, STRIKER)
        assertFalse(s.pocketed[w0])
        s.assertNoOverlaps()
        assertTrue("the centre itself is taken by the queen", s.x[w0] != 0.0 || s.y[w0] != 0.0)
    }

    @Test
    fun coloursSwapSeatsOnTheNextBoardAndPointsCarryOver() {
        val s = Rules.newMatch(1L)
        assertEquals(SEAT_HOST, s.whiteSeat)
        s.sink(1, 2, 3, 4, 5, 6, 7, 8)
        shot(s, QUEEN, w0)
        val next = Rules.nextBoard(s)
        assertEquals(2, next.board)
        assertEquals(SEAT_GUEST, next.whiteSeat)
        assertEquals(BLACK, next.colourOf(SEAT_HOST))
        assertEquals(12, next.points[SEAT_HOST])
        assertEquals(WHITE, next.toMove)
        assertEquals(0, next.turn)
        assertEquals(9, next.onBoard(WHITE))
        assertFalse(next.isOver)
    }

    @Test
    fun onlyForwardShotsWithinTheSpeedLimitByThePlayerToMoveAreLegal() {
        val s = Rules.newMatch(1L)
        assertTrue(Rules.isLegalShot(s, WHITE, 0.0, 0.0, 150.0))
        assertTrue(Rules.isLegalShot(s, WHITE, -15.0, 120.0, 100.0))
        assertFalse("backwards", Rules.isLegalShot(s, WHITE, 0.0, 0.0, -150.0))
        assertFalse("sideways only", Rules.isLegalShot(s, WHITE, 0.0, 150.0, 0.0))
        assertFalse("too fast", Rules.isLegalShot(s, WHITE, 0.0, 0.0, MAX_SHOT_SPEED * 1.01))
        assertFalse("too slow", Rules.isLegalShot(s, WHITE, 0.0, 0.0, 1.0))
        assertFalse("off the baseline", Rules.isLegalShot(s, WHITE, 30.0, 0.0, 150.0))
        assertFalse("not black's turn", Rules.isLegalShot(s, BLACK, 0.0, 0.0, -150.0))
        assertFalse("not a number", Rules.isLegalShot(s, WHITE, 0.0, Double.NaN, 150.0))

        shot(s)
        assertTrue("black shoots the other way", Rules.isLegalShot(s, BLACK, 0.0, 0.0, -150.0))
        assertFalse(Rules.isLegalShot(s, BLACK, 0.0, 0.0, 150.0))
    }

    @Test
    fun theStrikerCannotBePlacedOnACoin() {
        val s = Rules.newMatch(1L)
        s.x[w0] = 5.0
        s.y[w0] = baselineY(WHITE)
        assertFalse(Rules.strikerFits(s, WHITE, 5.0))
        assertFalse(Rules.isLegalShot(s, WHITE, 5.0, 0.0, 150.0))
        val spot = Rules.nearestStrikerSpot(s, WHITE, 5.0)
        assertTrue(Rules.strikerFits(s, WHITE, spot))
        assertTrue("moved only as far as needed", Math.abs(spot - 5.0) < 4.0)
        assertTrue("a coin on white's baseline does not block black's", Rules.strikerFits(s, BLACK, 5.0))
    }

    @Test
    fun hashCoversPositionsAndRules() {
        val a = Rules.newMatch(1L)
        val b = Rules.newMatch(1L)
        assertEquals(a.hash(), b.hash())
        b.x[3] = Math.nextUp(b.x[3])
        assertTrue("one bit of one position", a.hash() != b.hash())
        val c = Rules.newMatch(1L)
        c.due[BLACK] = 1
        assertTrue(a.hash() != c.hash())
        assertEquals(a.hash(), a.copy().hash())
        assertEquals(WHITE, ownerOf(w0))
    }
}
