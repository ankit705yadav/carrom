package app.carrom.p2p.data

import carrom.core.net.Chat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LinesTest {
    @Test
    fun aLineIsChangedAddedOrTakenOut() {
        val two = listOf("a", "b")
        assertEquals(listOf("a", "c d"), Lines.changed(two, 1, "  c \n d "))
        assertEquals(listOf("b"), Lines.changed(two, 0, "  "))
        assertEquals(listOf("a", "b", "c"), Lines.changed(two, 2, "c"))
        assertEquals("nothing to add", two, Lines.changed(two, 2, " "))
        assertEquals(emptyList<String>(), Lines.changed(listOf("a"), 0, ""))
        val full = List(Lines.MOST) { "$it" }
        assertEquals("full", full, Lines.changed(full, Lines.MOST, "one more"))
    }

    @Test
    fun everyLineCanBeSentAsItStands() {
        assertTrue("room for one of their own", Lines.FIRST.size < Lines.MOST)
        val long = "x".repeat(Lines.LONGEST - 1) + "\uD83D\uDE00"
        for (line in Lines.FIRST + listOf(long, "\uD83D\uDC4D\uD83C\uDFFD haan!", "\u0936\u093E\u092C\u093E\u0936").map { Lines.clean(it)!! }) {
            assertEquals(line, Chat.clean(line))
            assertTrue(line.length <= Lines.LONGEST)
        }
    }

    @Test
    fun whatIsKeptComesBack() {
        for (lines in listOf(Lines.FIRST, emptyList(), listOf("\"quoted\", [and] so on", "\uD83D\uDE4F"))) assertEquals(lines, Lines.read(Lines.write(lines)))
        for (broken in listOf("", "{}", "[1,", "nonsense")) assertNull(broken, Lines.read(broken))
        assertEquals("too many, and one of nothing", Lines.MOST, Lines.read(Lines.write(List(20) { if (it == 3) " " else "$it" }))!!.size)
    }
}
