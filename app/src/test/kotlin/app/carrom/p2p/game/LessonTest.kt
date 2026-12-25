package app.carrom.p2p.game

import carrom.core.match.MatchSession
import carrom.core.rules.GameState
import carrom.core.rules.QUEEN_COVERED
import carrom.core.rules.QUEEN_ON_BOARD
import carrom.core.rules.QueenEvent
import carrom.core.rules.Rules
import carrom.core.rules.ShotSummary
import carrom.core.sim.BLACK
import carrom.core.sim.COIN_COUNT
import carrom.core.sim.WHITE
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * A lesson scripts only the finger. What follows is the game's own doing, so
 * each one is played here from start to finish to see that the rule it is
 * there to show is the thing that happens.
 */
class LessonTest {
    private fun play(lesson: Lesson): Pair<GameState, List<ShotSummary>> {
        val session = MatchSession(localSeat = null, isHost = true, initial = lesson.before(), transport = null)
        val said = ArrayList<ShotSummary>()
        for (pull in lesson.pulls) {
            val state = session.state
            assertEquals("$lesson: white is to shoot", WHITE, state.toMove)
            assertEquals("$lesson: the striker can be put where the script puts it", pull.strikerX, Rules.nearestStrikerSpot(state, WHITE, pull.strikerX), 0.0)
            assertTrue("$lesson: the pull is one a finger can make", Math.hypot(pull.x, pull.y) <= GameController.MAX_PULL_CM && pull.y < 0)
            val shot = GameController.shotFor(state, pull.strikerX, pull.x, pull.y) ?: error("$lesson: letting go makes no shot")
            assertTrue("$lesson: the shot is taken", session.shoot(shot.strikerX, shot.vx, shot.vy))
            var seconds = 0
            while (session.advance(2400)) seconds++
            assertTrue("$lesson: it is over in good time ($seconds s)", seconds < 9)
            said += session.lastSummary!!
        }
        assertFalse("$lesson: the board goes on", session.state.isOver)
        return session.state to said
    }

    @Test
    fun aPullBreaksThePack() {
        val before = Lesson.SHOT.before()
        val (after, said) = play(Lesson.SHOT)
        assertFalse(said.single().foul)
        val moved = (0 until COIN_COUNT).count { after.pocketed[it] || abs(after.x[it] - before.x[it]) + abs(after.y[it] - before.y[it]) > 1.0 }
        assertTrue("$moved men were moved", moved >= 10)
    }

    @Test
    fun yourOwnCoinGivesAnotherShot() {
        val (after, said) = play(Lesson.AGAIN)
        val shot = said.single()
        assertEquals(1, shot.ownPocketed)
        assertEquals(0, shot.opponentPocketed)
        assertTrue(shot.keptTurn && !shot.foul)
        assertEquals(WHITE, after.toMove)
    }

    @Test
    fun theQueenIsPocketedAndThenCovered() {
        assertEquals(QUEEN_ON_BOARD, Lesson.QUEEN.before().queen)
        val (after, said) = play(Lesson.QUEEN)
        assertEquals(2, said.size)
        assertEquals(QueenEvent.POCKETED, said[0].queen)
        assertTrue("the turn is kept, to cover her", said[0].keptTurn && said[0].ownPocketed == 0 && !said[0].foul)
        assertEquals(QueenEvent.COVERED, said[1].queen)
        assertEquals(1, said[1].ownPocketed)
        assertEquals(QUEEN_COVERED, after.queen)
        assertEquals(WHITE, after.queenOwner)
    }

    @Test
    fun theStrikerDownIsAFoul() {
        val before = Lesson.FOUL.before()
        val (after, said) = play(Lesson.FOUL)
        val shot = said.single()
        assertTrue(shot.foul && !shot.keptTurn)
        assertEquals("a coin went down with the striker", 1, shot.ownPocketed)
        assertEquals("it comes back, and one more", 2, shot.returned.size)
        assertEquals("so white has one more on the board than before", before.onBoard(WHITE) + 1, after.onBoard(WHITE))
        assertEquals(BLACK, after.toMove)
    }

    @Test
    fun everyLessonSaysSomethingShort() {
        for (lesson in Lesson.entries) assertTrue(lesson.name, lesson.says.length in 20..120 && lesson.says.endsWith("."))
    }
}
