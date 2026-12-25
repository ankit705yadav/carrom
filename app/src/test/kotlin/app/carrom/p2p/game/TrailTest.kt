package app.carrom.p2p.game

import org.junit.Assert.assertEquals
import org.junit.Test

/** Which finger position a shot is taken from when the finger leaves the glass. */
class TrailTest {

    private val skid = 26f

    /** A pull out to (200, 300), held there from 400 ms to 900 ms. */
    private fun heldPull() = Trail().apply {
        add(0, 100f, 100f)
        add(200, 150f, 200f)
        add(400, 200f, 300f)
        add(900, 200f, 300f)
    }

    private fun Trail.placeAt(index: Int) = x[index] to y[index]

    @Test
    fun aFingerThatSkidsAsItLeavesShootsFromWhereItWasHeld() {
        val trail = heldPull()
        trail.add(970, 212f, 312f)
        assertEquals(200f to 300f, trail.placeAt(trail.settled(liftedAt = 1000, skid)))
    }

    @Test
    fun aSkidInTheVeryLastMomentIsIgnoredToo() {
        val trail = heldPull()
        trail.add(985, 206f, 306f)
        trail.add(998, 212f, 312f)
        assertEquals(200f to 300f, trail.placeAt(trail.settled(liftedAt = 1000, skid)))
    }

    @Test
    fun aPlaceTheFingerRestedAtBeforeLeavingIsTheAim() {
        val trail = heldPull()
        trail.add(940, 212f, 312f)
        assertEquals(212f to 312f, trail.placeAt(trail.settled(liftedAt = 1000, skid)))
    }

    @Test
    fun aFingerStillPullingIsTakenWhereItEnded() {
        val trail = heldPull()
        trail.add(970, 250f, 360f)
        assertEquals(250f to 360f, trail.placeAt(trail.settled(liftedAt = 1000, skid)))
    }

    @Test
    fun aFlickShorterThanTheWaitIsTakenWhereItEnded() {
        val trail = Trail()
        trail.add(0, 100f, 100f)
        trail.add(15, 104f, 110f)
        trail.add(30, 108f, 120f)
        assertEquals(108f to 120f, trail.placeAt(trail.settled(liftedAt = 35, skid)))
    }

    @Test
    fun aFingerThatNeverMovedGivesTheSpotItTouched() {
        val trail = Trail()
        trail.add(0, 100f, 100f)
        assertEquals(100f to 100f, trail.placeAt(trail.settled(liftedAt = 300, skid)))
    }

    @Test
    fun anEmptyTrailHasNoPlace() {
        assertEquals(-1, Trail().settled(liftedAt = 1000, skid))
    }

    @Test
    fun aLongDragStillFindsTheHeldPlaceAfterOldSamplesAreForgotten() {
        val trail = Trail()
        // Far more samples than the trail keeps: 2 seconds of dragging at 120 a second.
        for (i in 0 until 240) trail.add(i * 8L, 100f + i, 100f + 2 * i)
        trail.add(2400, 339f, 578f)
        trail.add(2470, 349f, 588f)
        assertEquals(339f to 578f, trail.placeAt(trail.settled(liftedAt = 2500, skid)))
    }
}
