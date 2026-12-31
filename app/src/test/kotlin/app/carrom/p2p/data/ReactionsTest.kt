package app.carrom.p2p.data

import carrom.core.net.Emoji
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReactionsTest {
    private val fire = "\uD83D\uDD25"

    @Test
    fun oneIsChangedAndTheOthersKeepTheirPlace() {
        val now = Reactions.changed(Reactions.FIRST, 2, fire)
        assertEquals(Reactions.FIRST.map { if (it == Reactions.FIRST[2]) fire else it }, now)
        for (wrong in listOf("", "x", fire + fire)) assertEquals(now, Reactions.changed(now, 0, wrong))
        assertEquals(now, Reactions.changed(now, 6, fire))
    }

    @Test
    fun oneThatIsThereAlreadyChangesPlaces() {
        val now = Reactions.changed(Reactions.FIRST, 0, Reactions.FIRST[5])
        assertEquals(Reactions.FIRST[5], now[0])
        assertEquals(Reactions.FIRST[0], now[5])
        assertEquals(Reactions.FIRST.toSet(), now.toSet())
        assertEquals(now, Reactions.changed(now, 0, now[0]))
    }

    @Test
    fun everyOneOnOfferCanBeSent() {
        for (e in Reactions.FIRST + Reactions.MANY) assertTrue(e, Emoji.isOne(e))
        assertTrue(Reactions.MANY.containsAll(Reactions.FIRST))
        assertEquals(Reactions.MANY.size, Reactions.MANY.toSet().size)
    }

    @Test
    fun whatIsKeptComesBack() {
        val own = Reactions.changed(Reactions.FIRST, 3, fire)
        assertEquals(own, Reactions.read(Reactions.write(own)))
        for (broken in listOf("", "[]", "{}", "nonsense", Reactions.write(own.drop(1)), Reactions.write(own.map { "a" }))) assertNull(broken, Reactions.read(broken))
    }
}
