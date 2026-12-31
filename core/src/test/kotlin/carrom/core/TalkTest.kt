package carrom.core

import carrom.core.match.Bot
import carrom.core.match.ChatLine
import carrom.core.match.MatchSession
import carrom.core.match.Rng
import carrom.core.match.Talk
import carrom.core.net.Caps
import carrom.core.net.Chat
import carrom.core.net.Emoji
import carrom.core.net.MemoryLink
import carrom.core.net.Msg
import carrom.core.net.PastLine
import carrom.core.net.Piece
import carrom.core.net.Pieces
import carrom.core.net.Protocol
import carrom.core.net.Transport
import carrom.core.net.VoiceNote
import carrom.core.net.toDto
import carrom.core.rules.Rules
import carrom.core.rules.SEAT_GUEST
import carrom.core.rules.SEAT_HOST
import carrom.core.sim.SIM_VERSION
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Two phones talking over the same line the match is played on, which may be cut at any moment. */
class TalkTest {

    private class Ear : Talk.Listener {
        val said = ArrayList<ChatLine>()
        val faces = ArrayList<Pair<Boolean, String>>()

        override fun onSaid(line: ChatLine) {
            said += line
        }

        val fetched = ArrayList<Pair<ChatLine, ByteArray?>>()
        var recalls = 0

        override fun onRecalled() {
            recalls++
        }

        override fun onFetched(line: ChatLine, sound: ByteArray?) {
            fetched += line to sound
        }

        override fun onReacted(mine: Boolean, emoji: String) {
            faces += mine to emoji
        }
    }

    private inner class Table(val hostCaps: Int = Caps.ALL, val guestCaps: Int = Caps.ALL) {
        val link = MemoryLink()
        var now = 0L
        var host = newHost()
        var guest = newGuest()
        var hostEar = Ear().also { host.talk.listener = it }
        var guestEar = Ear().also { guest.talk.listener = it }

        private fun newHost() = MatchSession(SEAT_HOST, isHost = true, Rules.newMatch(42L), link.a, caps = hostCaps, clock = { now })
        private fun newGuest() = MatchSession(SEAT_GUEST, isHost = false, Rules.newMatch(0L), link.b, caps = guestCaps, clock = { now })

        init {
            link.a.connect()
            link.b.connect()
            link.pump()
        }

        fun cut() {
            link.drop()
            link.restore()
            link.pump()
        }

        /** The joiner's app was killed: it comes back knowing nothing of what was said. */
        fun restartGuest(pump: Int = Int.MAX_VALUE) {
            link.drop()
            guest = newGuest()
            guestEar = Ear().also { guest.talk.listener = it }
            link.restore()
            link.pump(pump)
        }

        fun restartHost() {
            link.drop()
            host = newHost()
            hostEar = Ear().also { host.talk.listener = it }
            link.restore()
            link.pump()
        }

        /** Long enough for anybody to be allowed to say more. */
        fun rest() {
            now += VoiceNote.WINDOW_NANOS
        }
    }

    private fun words(talk: Talk) = talk.chat.map { (if (it.mine) "me: " else "you: ") + it.text }

    /** As a recorder would write it: a header on every 64 ms, and something in between. */
    private fun note(ms: Int, seed: Int = 1, body: Int = 185, rate: Int = 8, channels: Int = 1, profile: Int = 1): ByteArray {
        val size = body + 7
        val random = java.util.Random(seed.toLong())
        return ByteArray(size * (ms / 64)).also { out ->
            random.nextBytes(out)
            for (at in out.indices step size) {
                val head = intArrayOf(
                    0xff, 0xf1, profile shl 6 or (rate shl 2) or (channels shr 2), channels and 3 shl 6 or (size shr 11), size shr 3 and 255, size and 7 shl 5 or 0x1f, 0xfc,
                )
                head.forEachIndexed { i, b -> out[at + i] = b.toByte() }
            }
        }
    }

    @Test
    fun wordsAndFacesArriveInOrderAndAreAnsweredFor() {
        val t = Table()
        assertTrue(t.host.talk.canTalk && t.guest.talk.canSpeak)
        assertTrue(t.host.talk.say("Kya shot tha!"))
        val mine = t.host.talk.chat.single()
        assertTrue("on its way until the other phone has it", t.host.talk.isSending(mine))
        assertTrue(t.host.talk.say("  Ek   aur\nboard? "))
        assertTrue(t.guest.talk.react(Emoji.OLD[2]))
        t.link.pump()
        assertTrue(t.guest.talk.say("Queen meri hai"))
        t.link.pump()
        assertFalse(t.host.talk.isSending(mine))
        assertEquals(listOf("me: Kya shot tha!", "me: Ek aur board?", "you: Queen meri hai"), words(t.host.talk))
        assertEquals(listOf("you: Kya shot tha!", "you: Ek aur board?", "me: Queen meri hai"), words(t.guest.talk))
        assertEquals("each phone is told of each line once", words(t.host.talk).size, t.hostEar.said.size)
        assertEquals(3, t.guestEar.said.size)
        assertEquals(listOf(true to Emoji.OLD[2]), t.guestEar.faces)
        assertEquals(listOf(false to Emoji.OLD[2]), t.hostEar.faces)
    }

    @Test
    fun aVoiceNoteArrivesWhole() {
        val t = Table()
        val sound = note(9_600)
        assertTrue(t.guest.talk.speak(sound))
        t.link.pump()
        val line = t.host.talk.chat.single()
        assertEquals(9_600, line.note)
        assertArrayEquals(sound, t.host.talk.soundOf(line))
        assertArrayEquals("and can be heard again where it was made", sound, t.guest.talk.soundOf(t.guest.talk.chat.single()))
        assertFalse(t.guest.talk.isSending(t.guest.talk.chat.single()))
        assertTrue("its label says what it is", line.text.endsWith("10 s"))
        assertEquals("its sound is there when it is announced", 1, t.hostEar.said.size)
    }

    @Test
    fun talkingDoesNotTouchTheGame() {
        fun play(chatty: Boolean): List<Long> {
            val t = Table()
            val rng = Rng(5L)
            return List(8) { n ->
                val shooter = if (t.host.isLocalTurn()) t.host else t.guest
                val shot = Bot.bestShot(shooter.state, rng, tries = 4)
                assertTrue(shooter.shoot(shot.strikerX, shot.vx, shot.vy))
                if (chatty) {
                    // While the shot rolls on both phones, before and after the other has heard of it.
                    assertTrue(t.host.talk.say("shot $n"))
                    t.link.pump()
                    assertTrue(t.guest.talk.speak(note(1_280, n)))
                    assertTrue(t.guest.talk.react(Emoji.OLD[3]))
                    t.link.pump()
                    t.rest()
                }
                t.link.pump()
                t.host.finishShot()
                t.guest.finishShot()
                t.link.pump()
                assertEquals(t.host.state.hash(), t.guest.state.hash())
                assertEquals(0, t.host.desyncs + t.guest.desyncs + t.host.rejectedShots + t.guest.rejectedShots)
                if (chatty) assertEquals("heard while the shot was rolling", 2 * (n + 1), t.guest.talk.chat.size)
                t.host.state.hash()
            }
        }
        assertEquals(play(chatty = false), play(chatty = true))
    }

    /**
     * The line is cut after the first message, then after the second, and so
     * on through a whole conversation. Wherever that is, both phones end up
     * with everything that was said, once, in order, and nothing on its way.
     */
    @Test
    fun aCutAnywhereLosesNothingAndRepeatsNothing() {
        val long = note(15_000)
        assertTrue("the note goes in several pieces", Pieces.of(long).size > 4)
        fun talk(t: Table) {
            assertTrue(t.host.talk.say("one"))
            assertTrue(t.guest.talk.say("eins"))
            assertTrue(t.host.talk.speak(long))
            assertTrue(t.host.talk.say("three"))
            assertTrue(t.guest.talk.speak(note(1_280, 7)))
        }
        val all = Table().let { t ->
            talk(t)
            t.link.pump()
        }
        assertTrue("$all messages", all > 15)
        for (first in 0..all) for (second in listOf(0, 1, 3, all)) {
            val t = Table()
            talk(t)
            t.link.pump(first)
            // Cut once, and then again part way through putting it right.
            t.link.drop()
            assertFalse(t.host.talk.canTalk)
            t.link.restore()
            t.link.pump(second)
            t.cut()
            val where = "cut after $first and $second"
            for ((me, you) in listOf(t.host.talk to t.guest.talk, t.guest.talk to t.host.talk)) {
                val sent = me.chat.filter { it.mine }
                val got = you.chat.filter { !it.mine }
                assertEquals(where, sent.map { it.ref to it.text }, got.map { it.ref to it.text })
                assertTrue(where, sent.none(me::isSending))
                for ((a, b) in sent.zip(got)) assertArrayEquals(where, me.soundOf(a), you.soundOf(b))
            }
            assertEquals(where, 5, t.hostEar.said.size)
            assertEquals(where, 5, t.guestEar.said.size)
            assertEquals(where, 0, t.host.talk.refused + t.guest.talk.refused)
        }
    }

    /** What is sent goes along one line, in order, so whatever is in front of a shot holds it up. */
    @Test
    fun aShotDoesNotWaitForALongNote() {
        val t = Table()
        val sound = note(15_000)
        assertTrue(t.host.talk.speak(sound))
        val shot = Bot.bestShot(t.host.state, Rng(3L), tries = 4)
        assertTrue(t.host.shoot(shot.strikerX, shot.vx, shot.vy))
        assertTrue(t.host.talk.say("after the note"))
        t.link.pump(3)
        assertTrue("two pieces, and then the shot", t.guest.isRolling)
        assertTrue(t.guest.talk.chat.isEmpty())
        t.link.pump()
        assertEquals(listOf("you: ${VoiceNote.label(14_976)}", "you: after the note"), words(t.guest.talk))
        assertArrayEquals(sound, t.guest.talk.soundOf(t.guest.talk.chat.first()))
    }

    @Test
    fun aNoteTheOtherPhoneAlreadyHasIsNotSentTwice() {
        val t = Table()
        t.guest.talk.speak(note(15_000))
        // Everything arrives but the answer to the last piece.
        while (t.host.talk.chat.isEmpty()) t.link.pump(1)
        t.link.drop()
        assertTrue(t.guest.talk.isSending(t.guest.talk.chat.single()))
        t.link.restore()
        val messages = t.link.pump()
        assertFalse(t.guest.talk.isSending(t.guest.talk.chat.single()))
        assertEquals(1, t.host.talk.chat.size)
        assertTrue("$messages messages", messages < 10)
    }

    @Test
    fun aPhoneThatWasRestartedIsToldWhatWasSaid() {
        val t = Table()
        t.host.talk.say("before")
        t.link.pump()
        t.link.drop()
        assertFalse("nobody to hear it", t.host.talk.say("while away"))
        t.link.restore()
        t.link.pump()
        t.host.talk.say("lost with the app")
        t.restartGuest()
        assertEquals(listOf("you: before", "you: lost with the app"), words(t.guest.talk))
        assertEquals("only what it had never heard is news", listOf("lost with the app"), t.guestEar.said.map { it.text })
        assertEquals(listOf("me: before", "me: lost with the app"), words(t.host.talk))
        assertTrue(t.host.talk.chat.none(t.host.talk::isSending))
    }

    @Test
    fun nobodyCanSayTooMuchAtOnce() {
        val t = Table()
        repeat(Chat.MOST) { assertTrue(t.host.talk.say("line $it")); t.link.pump() }
        assertFalse(t.host.talk.say("one more"))
        assertFalse("faces count as well", t.host.talk.react(Emoji.OLD[0]))
        t.now += Chat.WINDOW_NANOS
        assertTrue(t.host.talk.say("later"))
        repeat(VoiceNote.MOST) { assertTrue(t.guest.talk.speak(note(1_280, it))); t.link.pump() }
        assertFalse(t.guest.talk.speak(note(1_280, 9)))
        t.rest()
        assertTrue(t.guest.talk.speak(note(1_280, 9)))
        // With nobody answering, only so many may wait.
        t.rest()
        val quiet = Table()
        var sent = 0
        repeat(20) { if (quiet.host.talk.say("x$it")) sent++; quiet.rest() }
        assertEquals(Chat.MOST, sent)
    }

    @Test
    fun onlySoManyLinesAndTheirSoundsAreKept() {
        val t = Table()
        t.guest.talk.speak(note(1_280))
        t.link.pump()
        val old = t.host.talk.chat.single()
        repeat(Chat.KEEP + 5) {
            t.rest()
            assertTrue(t.host.talk.say("line $it"))
            t.link.pump()
        }
        for (talk in listOf(t.host.talk, t.guest.talk)) {
            assertEquals(Chat.KEEP, talk.chat.size)
            assertEquals("line ${Chat.KEEP + 4}", talk.chat.last().text)
        }
        assertNull("the sound goes when the line does", t.host.talk.soundOf(old))
    }

    /** Puts what no honest build would send on the wire. */
    private fun Table.forge(vararg msgs: Msg) {
        for (m in msgs) link.b.send(Protocol.encode(m))
        link.pump()
    }

    @Test
    fun whatArrivesIsMeasuredBeforeItIsShown() {
        val t = Table()
        // Not as the cleaner leaves it: hidden marks, too long, or nothing.
        t.forge(Msg.Say(1, "abc\u202Edef"), Msg.Say(2, "x".repeat(Chat.MAX + 1)), Msg.Say(3, "   "), Msg.Say(4, ""), Msg.React(-1), Msg.React(99))
        assertTrue(t.host.talk.chat.isEmpty() && t.hostEar.faces.isEmpty())
        assertEquals(6, t.host.talk.refused)
        // Far more than anybody may say.
        t.forge(*Array(200) { Msg.Say(1000 + it, "spam $it") })
        assertEquals(Chat.MOST * 2, t.host.talk.chat.size)
        assertTrue("and the game goes on", t.host.synced && t.host.canShoot())
    }

    private fun parts(ref: Int, sound: ByteArray) = Pieces.of(sound).map { Msg.Note(ref, it) }.toTypedArray()

    @Test
    fun aBrokenNoteIsNotShown() {
        val good = note(1_280)
        val broken = listOf(
            "not sound at all" to ByteArray(500) { it.toByte() },
            "cut short" to good.copyOf(good.size - 3),
            "another rate" to note(1_280, rate = 4),
            "two channels" to note(1_280, channels = 2),
            "another kind" to note(1_280, profile = 0),
            "too long" to note(VoiceNote.LONGEST_MS + 640, body = 20),
        )
        for ((what, sound) in broken) {
            assertNull(what, VoiceNote.lengthMs(sound))
            val t = Table()
            assertFalse(what, t.guest.talk.speak(sound))
            t.forge(*parts(5, sound))
            assertTrue(what, t.host.talk.chat.isEmpty() && t.host.talk.refused > 0)
        }
        val t = Table()
        val whole = Pieces.of(note(15_000)).map { Msg.Note(7, it) }
        // A piece missing, two the wrong way round, one from another note, one that is not base 64.
        t.forge(*whole.filterIndexed { i, _ -> i != 2 }.toTypedArray())
        t.forge(whole[0], whole[2], whole[1], *whole.drop(3).toTypedArray())
        t.forge(whole[0], Msg.Note(8, whole[1].piece), *whole.drop(2).toTypedArray())
        t.forge(Msg.Note(9, Piece(0, 1, "%%%")), Msg.Note(9, Piece(0, 1_000_000, "AAAA")), Msg.Note(9, Piece(-1, 1, "AAAA")))
        assertTrue(t.host.talk.chat.isEmpty())
        // And none of that is in the way of a proper one.
        t.forge(*whole.toTypedArray())
        assertEquals(1, t.host.talk.chat.size)
    }

    @Test
    fun anOlderBuildIsNotSentWhatItCannotShow() {
        val silent = Table(guestCaps = Caps.NONE)
        assertTrue("it plays all the same", silent.host.synced && silent.host.canShoot())
        assertFalse(silent.host.talk.canTalk)
        assertTrue(silent.host.talk.theyAreOlder)
        assertFalse(silent.host.talk.say("hello") || silent.host.talk.react(Emoji.OLD[4]) || silent.host.talk.speak(note(1_280)))
        assertEquals("nothing went out", 0, silent.link.pump())
        val mute = Table(guestCaps = Caps.TALK)
        assertTrue(mute.host.talk.say("hello"))
        assertFalse(mute.host.talk.canSpeak || mute.host.talk.speak(note(1_280)))
        assertFalse(Table().host.talk.theyAreOlder)
    }

    @Test
    fun somebodyNewInTheSeatHearsNothingOfWhatWasSaid() {
        val t = Table()
        t.host.talk.say("for my friend only")
        t.link.pump()
        t.host.talk.say("not delivered")
        t.link.drop()
        t.host.forgetPeer()
        assertTrue(t.host.talk.chat.isEmpty())
        t.restartGuest()
        assertTrue(t.guest.talk.chat.isEmpty())
        assertEquals(0, t.guestEar.recalls)
        assertTrue(t.host.talk.say("hello, whoever you are"))
        t.link.pump()
        assertEquals(listOf("you: hello, whoever you are"), words(t.guest.talk))
    }

    @Test
    fun leavingEndsTheTalking() {
        val t = Table()
        t.guest.leave()
        t.link.pump()
        assertTrue(t.host.peerLeft)
        assertFalse(t.host.talk.canTalk || t.host.talk.say("come back"))
    }

    @Test
    fun wordsAreCleaned() {
        assertEquals("a b", Chat.clean(" a\t\n b\u200B "))
        for (nothing in listOf("", "  \n", "\u200D\uFE0F", "\u202E")) assertNull(Chat.clean(nothing))
        // Joiners are part of the spelling in Hindi and in family emoji.
        for (kept in listOf("\u0915\u094D\u200D\u0937", "\uD83D\uDC68\u200D\uD83D\uDC69\u200D\uD83D\uDC67")) assertEquals(kept, Chat.clean(kept))
        val long = "x".repeat(Chat.MAX - 1) + "\uD83D\uDE00"
        assertEquals("an emoji is not cut in half", Chat.MAX - 1, Chat.clean(long)!!.length)
        for (s in listOf(long, "x".repeat(Chat.MAX - 1) + " y", " a\n")) assertEquals("what is clean stays as it is", Chat.clean(s), Chat.clean(Chat.clean(s)!!))
    }

    @Test
    fun everyMessageFitsAFrame() {
        val limit = 64 * 1024
        for (piece in Pieces.of(ByteArray(VoiceNote.MAX_BYTES) { it.toByte() })) {
            val frame = Protocol.encode(Msg.Note(Int.MIN_VALUE, piece))
            assertTrue("${frame.size}", frame.size < limit / 4)
            assertNotNull(Protocol.decode(frame))
        }
        assertTrue(Protocol.encode(Msg.Say(Int.MIN_VALUE, "\uD83D\uDE00".repeat(Chat.MAX / 2))).size < 2_000)
        // The longest there are, in the letters that take the most room.
        val full = Msg.Past(List(Chat.KEEP) { PastLine(false, Int.MIN_VALUE + it, "\u0915".repeat(Chat.MAX), VoiceNote.LONGEST_MS) })
        assertTrue(Protocol.encode(full).size < limit / 2)
    }

    /** A conversation with everything in it, all of it heard. */
    private fun Table.converse() {
        assertTrue(host.talk.say("one"))
        link.pump()
        assertTrue(guest.talk.say("eins"))
        link.pump()
        assertTrue(host.talk.speak(note(9_600)))
        link.pump()
        assertTrue(guest.talk.speak(note(1_280, 7)))
        link.pump()
        assertTrue(host.talk.say("two"))
        link.pump()
        rest()
    }

    private fun mirrored(talk: Talk) = talk.chat.map { it.copy(mine = !it.mine) }

    @Test
    fun whicheverPhoneWasRestartedGetsTheChatBack() {
        for (which in listOf("guest", "host")) {
            val t = Table()
            t.converse()
            if (which == "guest") t.restartGuest() else t.restartHost()
            val (back, ear) = if (which == "guest") t.guest.talk to t.guestEar else t.host.talk to t.hostEar
            val kept = if (which == "guest") t.host.talk else t.guest.talk
            assertEquals(which, 5, back.chat.size)
            assertEquals(which, mirrored(kept), back.chat)
            assertEquals(1, ear.recalls)
            assertTrue("none of it is news", ear.said.isEmpty())
            assertEquals(0, t.host.talk.refused + t.guest.talk.refused)
            t.cut()
            assertEquals("asked once is enough", 1, ear.recalls)
            assertTrue(back.say("where were we?"))
            t.link.pump()
            assertEquals(mirrored(kept), back.chat)
        }
    }

    /** The line goes at every step of asking and being told, while both go on talking. */
    @Test
    fun aCutWhileBeingToldLosesNothingAndRepeatsNothing() {
        for (first in 0..12) for (second in listOf(0, 1, 2, 3, 5, 100)) {
            val t = Table()
            t.converse()
            t.link.drop()
            t.link.restore()
            t.link.pump()
            assertTrue(t.host.talk.say("lost with the app"))
            t.restartGuest(first)
            if (t.guest.talk.canTalk) assertTrue(t.guest.talk.say("I am back"))
            val spoke = t.guest.talk.chat.any { it.text == "I am back" }
            t.link.pump(1)
            t.link.drop()
            t.link.restore()
            t.link.pump(second)
            t.cut()
            val where = "cut after $first and $second"
            assertEquals(where, if (spoke) 7 else 6, t.host.talk.chat.size)
            assertEquals(where, mirrored(t.host.talk).toSet(), t.guest.talk.chat.toSet())
            assertEquals(where, t.host.talk.chat.size, t.guest.talk.chat.size)
            assertEquals(where, listOf("one", "eins", VoiceNote.label(9_600), VoiceNote.label(1_280), "two"), t.guest.talk.chat.take(5).map { it.text })
            assertTrue(where, t.guest.talk.chat.none(t.guest.talk::isSending) && t.host.talk.chat.none(t.host.talk::isSending))
            assertEquals(where, 0, t.host.talk.refused + t.guest.talk.refused)
            assertEquals(where, 1, t.guestEar.recalls)
        }
    }

    @Test
    fun theSoundOfAnOldNoteIsFetchedWhenItIsWanted() {
        val t = Table()
        t.converse()
        t.restartGuest()
        val notes = t.guest.talk.chat.filter { it.note > 0 }
        assertEquals(2, notes.size)
        for (line in notes) {
            assertNull(t.guest.talk.soundOf(line))
            assertTrue(t.guest.talk.fetch(line))
            t.link.pump()
            val there = t.host.talk.soundOf(line.copy(mine = !line.mine))
            assertNotNull(there)
            assertArrayEquals(there, t.guest.talk.soundOf(line))
            assertArrayEquals(there, t.guestEar.fetched.last().second)
            assertFalse("it is here", t.guest.talk.fetch(line))
        }
        assertFalse("words have no sound", t.guest.talk.fetch(t.guest.talk.chat.first()))
        // A shot made meanwhile has one piece in front of it at most.
        t.restartGuest()
        assertTrue(t.guest.talk.fetch(notes[0]))
        t.link.pump(1)
        val shot = Bot.bestShot(t.host.state, Rng(3L), tries = 4)
        assertTrue(t.host.shoot(shot.strikerX, shot.vx, shot.vy))
        t.link.pump(3)
        assertTrue(t.guest.isRolling)
        // Cut off half way, it says so, and can be asked for again.
        t.link.drop()
        assertEquals(notes[0] to null, t.guestEar.fetched.last())
        assertFalse(t.guest.talk.fetch(notes[0]))
        t.link.restore()
        t.link.pump()
        assertTrue(t.guest.talk.fetch(notes[0]))
        t.link.pump()
        assertNotNull(t.guestEar.fetched.last().second)
        // Nor has the other phone kept it if it was closed since.
        t.restartHost()
        t.restartGuest()
        assertTrue(t.guest.talk.fetch(notes[0]))
        t.link.pump()
        assertNull(t.guestEar.fetched.last().second)
        assertEquals(0, t.host.talk.refused + t.guest.talk.refused)
    }

    @Test
    fun nobodyIsToldThePastUnasked() {
        val t = Table()
        t.converse()
        val before = t.host.talk.chat.toList()
        val lie = PastLine(false, 1, "you said this")
        t.forge(Msg.Past(listOf(lie)), Msg.Sound(true, before[2].ref, Piece(0, 1, "AAAA")), Msg.Sound(false, 5))
        assertEquals(before, t.host.talk.chat)
        assertEquals(3, t.host.talk.refused)
        // It has been told on this connection already.
        t.forge(Msg.Recall())
        assertEquals(4, t.host.talk.refused)
        // Nor may it be asked for sounds without end.
        t.forge(*Array(200) { Msg.Fetch(false, before[2].ref, it % 3) })
        assertTrue(t.host.talk.refused > 100)
        assertTrue("and the game goes on", t.host.synced && t.host.canShoot())
    }

    /** What a phone that has just started makes of being told [past] by somebody who may not be honest. */
    private fun told(vararg past: Msg.Past): MatchSession {
        val link = MemoryLink()
        val asking = MatchSession(SEAT_HOST, isHost = true, Rules.newMatch(42L), link.a, clock = { 0L })
        link.b.listener = object : Transport.Listener {
            override fun onConnected() {
                val state = Rules.newMatch(42L)
                link.b.send(Protocol.encode(Msg.Sync(state.toDto(), state.hash(), false, SIM_VERSION, "", Caps.ALL)))
            }

            override fun onDisconnected() = Unit

            override fun onMessage(frame: ByteArray) {
                if (Protocol.decode(frame) is Msg.Recall) for (p in past) link.b.send(Protocol.encode(p))
            }
        }
        link.a.connect()
        link.b.connect()
        link.pump()
        assertTrue(asking.synced)
        return asking
    }

    @Test
    fun thePastIsMeasuredAsWell() {
        val lines = listOf(
            PastLine(true, 1, "fine"), PastLine(true, 1, "the same number"), PastLine(true, 2, "a\u202Eb"), PastLine(false, 3, ""),
            PastLine(true, 4, "not a label", 1_280), PastLine(true, 5, VoiceNote.label(999_000), 999_000), PastLine(true, 6, "x", -1),
        )
        val talk = told(Msg.Past(lines)).talk
        assertEquals(listOf("you: fine"), words(talk))
        assertEquals(5, talk.refused)
        val twice = told(Msg.Past(lines.take(1)), Msg.Past(listOf(PastLine(false, 9, "and another thing")))).talk
        assertEquals("asked once, told once", listOf("you: fine"), words(twice))
        val endless = told(Msg.Past(List(Chat.KEEP + 1) { PastLine(true, it, "line $it") })).talk
        assertTrue(endless.chat.isEmpty() && endless.refused == 1)
    }

    /** Going back and forth between two notes leaves pieces of both on the way. */
    @Test
    fun changingOnesMindAboutANoteDoesNotSpoilIt() {
        val t = Table()
        t.converse()
        t.restartGuest()
        val (long, short) = t.guest.talk.chat.filter { it.note > 0 }
        for (line in listOf(long, short, long, long)) assertTrue(t.guest.talk.fetch(line))
        t.link.pump()
        assertArrayEquals(t.host.talk.soundOf(long.copy(mine = !long.mine)), t.guest.talk.soundOf(long))
        assertEquals(1, t.guestEar.fetched.size)
    }

    @Test
    fun aBuildThatKnowsNoPastIsNotAskedForIt() {
        val before = Caps.TALK or Caps.VOICE or Caps.EMOJI
        val t = Table(guestCaps = before)
        assertEquals("nothing went out", 0, t.link.pump())
        t.host.talk.say("hello")
        t.link.pump()
        t.restartGuest()
        assertTrue(t.guest.talk.chat.isEmpty())
        t.restartHost()
        assertTrue(t.host.talk.chat.isEmpty())
        assertEquals(0, t.host.talk.refused + t.guest.talk.refused)
    }

    @Test
    fun anyEmojiCanBeAReaction() {
        val t = Table()
        assertTrue(t.host.talk.react(FIRE))
        assertFalse(t.host.talk.react("x") || t.host.talk.react(FIRE + FIRE) || t.host.talk.react(""))
        t.link.pump()
        assertEquals(listOf(true to FIRE), t.hostEar.faces)
        assertEquals(listOf(false to FIRE), t.guestEar.faces)
        assertTrue("it is not a line of the chat", t.guest.talk.chat.isEmpty())
        // What is not exactly one emoji is not shown, wherever it says it is from.
        t.forge(Msg.React(-1, "hello"), Msg.React(-1), Msg.React(99), Msg.React(0, "$FIRE$FIRE"))
        assertEquals(1, t.hostEar.faces.size)
        assertEquals(4, t.host.talk.refused)
    }

    /** A build of 0.6.0 knows six faces, by their position. */
    @Test
    fun anOlderBuildIsSentAnEmojiItCanShow() {
        val t = Table(guestCaps = Caps.TALK or Caps.VOICE)
        assertFalse(t.host.talk.theyAreOlder)
        assertTrue(t.host.talk.react(Emoji.OLD[5]) && t.host.talk.react(FIRE))
        t.link.pump()
        assertEquals(listOf(false to Emoji.OLD[5]), t.guestEar.faces)
        assertEquals("the other one as words", listOf("you: $FIRE"), words(t.guest.talk))
        assertEquals("and what it sends has no emoji in it", Emoji.OLD[3], Emoji.read(3, ""))
    }

    @Test
    fun oneEmojiIsToldFromAnythingElse() {
        val each = listOf(
            FIRE, "\uD83D\uDC4D\uD83C\uDFFD", "\u2764\uFE0F", "\u2764\uFE0F\u200D\uD83D\uDD25", "\uD83C\uDDEE\uD83C\uDDF3", "1\uFE0F\u20E3",
            "\uD83D\uDC69\uD83C\uDFFD\u200D\u2764\uFE0F\u200D\uD83D\uDC8B\u200D\uD83D\uDC68\uD83C\uDFFE",
        ) + Emoji.OLD
        for (e in each) {
            assertTrue(e, Emoji.isOne(e))
            assertEquals("it can go as words", e, Chat.clean(e))
            assertEquals(e, Emoji.first("so $e$FIRE"))
            for (not in listOf("$e$e", "$e ", "a$e", e + "a")) assertFalse(not, Emoji.isOne(not))
        }
        for (none in listOf("", " ", "a", "7", "#", "\u0928\u092E", "\uD83C\uDDEE", "\uD83D", "\u200D", "\uFE0F")) assertNull(none, Emoji.first(none))
        assertNull("no end to it", Emoji.first(List(30) { FIRE }.joinToString("\u200D")))
    }

    private companion object {
        const val FIRE = "\uD83D\uDD25"
    }
}
