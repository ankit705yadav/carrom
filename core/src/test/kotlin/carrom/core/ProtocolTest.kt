package carrom.core

import carrom.core.match.Bot
import carrom.core.match.MatchSession
import carrom.core.match.Rng
import carrom.core.net.MemoryLink
import carrom.core.net.Msg
import carrom.core.net.Protocol
import carrom.core.net.Refusal
import carrom.core.net.toDto
import carrom.core.net.toState
import carrom.core.rules.Rules
import carrom.core.rules.SEAT_GUEST
import carrom.core.rules.SEAT_HOST
import carrom.core.sim.BLACK
import carrom.core.sim.WHITE
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProtocolTest {

    private class Table(matchId: Long = 42L) {
        val link = MemoryLink()
        // The guest has not heard from the host yet, so it starts on a placeholder match.
        val host = MatchSession(SEAT_HOST, isHost = true, Rules.newMatch(matchId), link.a)
        val guest = MatchSession(SEAT_GUEST, isHost = false, Rules.newMatch(0L), link.b)

        fun connect() {
            link.a.connect()
            link.b.connect()
            link.pump()
        }

        fun mover(): MatchSession = if (host.isLocalTurn()) host else guest

        /** One whole shot: aim, release, both devices simulate, boards compared. */
        fun play(rng: Rng, tries: Int = 8) {
            val shooter = mover()
            val shot = Bot.bestShot(shooter.state, rng, tries)
            assertTrue("shot refused", shooter.shoot(shot.strikerX, shot.vx, shot.vy))
            link.pump()
            host.finishShot()
            guest.finishShot()
            link.pump()
        }

        fun assertInStep() {
            assertEquals(host.state.board, guest.state.board)
            assertEquals(host.state.turn, guest.state.turn)
            assertEquals(host.state.hash(), guest.state.hash())
            // Every board the game can reach must be one the other device will accept.
            assertNotNull("a real board was turned away", host.state.toDto().toState())
        }
    }

    @Test
    fun connectingBringsTheGuestOntoTheHostsMatch() {
        val t = Table()
        assertFalse(t.guest.synced)
        t.connect()
        assertTrue(t.host.synced && t.guest.synced)
        assertEquals(42L, t.guest.state.matchId)
        t.assertInStep()
        assertTrue("host is white and breaks", t.host.isLocalTurn())
        assertFalse(t.guest.isLocalTurn())
        assertEquals(WHITE, t.host.localColour())
        assertEquals(BLACK, t.guest.localColour())
    }

    @Test
    fun aFullBoardStaysInStepAndARematchSwapsTheBreak() {
        val t = Table()
        t.connect()
        val rng = Rng(11L)
        var shots = 0
        while (!t.host.state.isOver) {
            t.play(rng)
            t.assertInStep()
            assertFalse(t.guest.awaitingResult || t.host.awaitingResult)
            shots++
            assertTrue("board did not finish in $shots shots", shots < 600)
        }
        assertEquals(0, t.host.desyncs)
        assertEquals(0, t.guest.desyncs)
        assertEquals(0, t.host.rejectedShots + t.guest.rejectedShots)
        assertTrue(t.guest.state.isOver)
        val winnerPoints = t.host.state.lastPoints
        assertEquals(winnerPoints, t.host.state.points[0] + t.host.state.points[1])
        println("full board: $shots shots, winner colour ${t.host.state.winner}, $winnerPoints points")

        // Neither starts the next board alone.
        t.host.requestRematch()
        t.link.pump()
        assertEquals(1, t.host.state.board)
        assertTrue(t.guest.remoteWantsRematch)
        t.guest.requestRematch()
        t.link.pump()
        assertEquals(2, t.host.state.board)
        t.assertInStep()
        assertTrue("the guest is white on the second board and breaks", t.guest.isLocalTurn())
        assertEquals(WHITE, t.guest.localColour())

        repeat(6) {
            t.play(rng)
            t.assertInStep()
        }
        assertEquals(0, t.host.desyncs + t.guest.desyncs)
    }

    @Test
    fun aReplayThatDisagreesTakesTheShootersBoardAndCountsADesync() {
        val t = Table()
        t.connect()
        // Knock one coin a hair out of place on the guest only.
        t.guest.state.x[3] = Math.nextUp(t.guest.state.x[3])
        val before = t.guest.state.hash()
        assertTrue(before != t.host.state.hash())

        t.play(Rng(5L))
        assertEquals(1, t.guest.desyncs)
        assertEquals(0, t.host.desyncs)
        t.assertInStep()
    }

    @Test
    fun aShotOutOfTurnOrAgainstTheRulesIsRefused() {
        val t = Table()
        t.connect()
        // The guest is black and it is white's turn.
        val s = t.host.state
        val outOfTurn = Msg.Shot(s.board, s.turn, 0.0.toRawBits(), 0.0.toRawBits(), (-150.0).toRawBits())
        t.host.onMessage(Protocol.encode(outOfTurn))
        assertEquals(1, t.host.rejectedShots)
        assertFalse(t.host.isRolling)

        // White's shot, but far over the speed limit.
        val tooFast = Msg.Shot(s.board, s.turn, 0.0.toRawBits(), 0.0.toRawBits(), 5000.0.toRawBits())
        t.guest.onMessage(Protocol.encode(tooFast))
        assertEquals(1, t.guest.rejectedShots)
        assertFalse(t.guest.isRolling)

        // A stale turn number.
        val stale = Msg.Shot(s.board, s.turn + 3, 0.0.toRawBits(), 0.0.toRawBits(), 150.0.toRawBits())
        t.guest.onMessage(Protocol.encode(stale))
        assertEquals(2, t.guest.rejectedShots)
    }

    @Test
    fun aShotLostToADroppedConnectionIsRecoveredOnReconnect() {
        val t = Table()
        t.connect()
        val rng = Rng(3L)
        repeat(3) { t.play(rng) }
        t.assertInStep()

        // The shooter releases, then the link drops before anything is delivered.
        val shooter = t.mover()
        val other = if (shooter === t.host) t.guest else t.host
        val shot = Bot.bestShot(shooter.state, rng, 4)
        assertTrue(shooter.shoot(shot.strikerX, shot.vx, shot.vy))
        t.link.drop()
        shooter.finishShot()
        assertFalse(shooter.connected)
        assertFalse("no shooting while the opponent is away", shooter.canShoot())
        assertEquals(other.state.turn + 1, shooter.state.turn)

        t.link.restore()
        t.link.pump()
        t.assertInStep()
        assertTrue(t.host.synced && t.guest.synced)
        assertEquals("catching up after a drop is not a desync", 0, t.host.desyncs + t.guest.desyncs)

        repeat(3) { t.play(rng) }
        t.assertInStep()
    }

    @Test
    fun aDropWhileTheOpponentsShotIsReplayingIsRecovered() {
        val t = Table()
        t.connect()
        val rng = Rng(9L)
        val shooter = t.mover()
        val other = if (shooter === t.host) t.guest else t.host
        val shot = Bot.bestShot(shooter.state, rng, 4)
        assertTrue(shooter.shoot(shot.strikerX, shot.vx, shot.vy))
        t.link.pump()
        assertTrue(other.isRolling)
        shooter.finishShot() // the result is queued...
        t.link.drop() // ...and lost
        other.finishShot()
        assertTrue(other.awaitingResult)

        t.link.restore()
        t.link.pump()
        assertFalse(other.awaitingResult)
        t.assertInStep()
        assertEquals(0, t.host.desyncs + t.guest.desyncs)
    }

    @Test
    fun shotsThatArriveWhileTheLastOneIsStillReplayingWaitTheirTurn() {
        val t = Table()
        t.connect()
        val rng = Rng(17L)
        var quickShots = 0
        var guard = 0
        while (quickShots < 3 && guard++ < 400 && !t.host.state.isOver) {
            val shooter = t.mover()
            val other = if (shooter === t.host) t.guest else t.host
            val shot = Bot.bestShot(shooter.state, rng, 8)
            assertTrue(shooter.shoot(shot.strikerX, shot.vx, shot.vy))
            t.link.pump()
            assertTrue(other.isRolling)
            shooter.finishShot() // the shooter's screen is done; the other is still watching
            if (shooter.isLocalTurn()) {
                // Pocketed a coin, so shoots again at once.
                val again = Bot.bestShot(shooter.state, rng, 8)
                assertTrue(shooter.shoot(again.strikerX, again.vx, again.vy))
                shooter.finishShot()
                t.link.pump()
                assertTrue("the second shot is waiting", other.isBehind)
                other.finishShot() // first replay ends, second starts by itself
                assertTrue(other.isRolling)
                assertFalse(other.isBehind)
                quickShots++
            }
            other.finishShot()
            t.link.pump()
            t.assertInStep()
            assertFalse(other.awaitingResult)
        }
        assertEquals("needed three quick follow-up shots", 3, quickShots)
        assertEquals(0, t.host.rejectedShots + t.guest.rejectedShots)
        assertEquals(0, t.host.desyncs + t.guest.desyncs)
    }

    @Test
    fun aRematchRequestLostToADropIsRepeatedOnReconnect() {
        val t = Table()
        t.connect()
        val rng = Rng(11L)
        var shots = 0
        while (!t.host.state.isOver && shots++ < 600) t.play(rng)
        assertTrue(t.host.state.isOver)

        t.link.drop()
        t.host.requestRematch() // sent into the void
        t.link.restore()
        t.link.pump()
        assertTrue(t.guest.remoteWantsRematch)
        t.guest.requestRematch()
        t.link.pump()
        assertEquals(2, t.host.state.board)
        t.assertInStep()
    }

    @Test
    fun theOpponentsAimIsVisibleUntilTheyShoot() {
        val t = Table()
        t.connect()
        assertNull(t.guest.remoteAim)
        t.host.aim(4.5, 30.0, 140.0, pulling = true)
        t.link.pump()
        val aim = assertNotNullAnd(t.guest.remoteAim)
        assertEquals(4.5, aim.strikerX, 0.0)
        assertEquals(140.0, aim.vy, 0.0)
        assertTrue(aim.pulling)

        // Aiming out of turn is not sent at all.
        t.guest.aim(1.0, 0.0, -120.0, pulling = true)
        t.link.pump()
        assertNull(t.host.remoteAim)

        assertTrue(t.host.shoot(4.5, 30.0, 140.0))
        t.link.pump()
        assertNull("cleared when the shot starts", t.guest.remoteAim)
    }

    @Test
    fun passAndPlayNeedsNoNetwork() {
        val local = MatchSession(localSeat = null, isHost = true, Rules.newMatch(1L), transport = null)
        val rng = Rng(21L)
        assertTrue(local.canShoot())
        var shots = 0
        while (!local.state.isOver && shots++ < 600) {
            val shot = Bot.bestShot(local.state, rng, 8)
            assertTrue(local.shoot(shot.strikerX, shot.vx, shot.vy))
            assertTrue(local.isRolling)
            local.finishShot()
            assertFalse(local.awaitingResult)
        }
        assertTrue(local.state.isOver)
        local.requestRematch()
        assertEquals(2, local.state.board)
        assertTrue(local.canShoot())
    }

    @Test
    fun advancingInSmallStepsMatchesFinishingAtOnce() {
        val a = MatchSession(null, true, Rules.newMatch(1L), null)
        val b = MatchSession(null, true, Rules.newMatch(1L), null)
        val shot = Bot.randomShot(a.state, Rng(2L))
        a.shoot(shot.strikerX, shot.vx, shot.vy)
        b.shoot(shot.strikerX, shot.vx, shot.vy)
        a.finishShot()
        var frames = 0
        while (b.advance(37)) frames++ // an awkward number of steps per frame
        assertTrue(frames > 10)
        assertEquals(a.state.hash(), b.state.hash())
    }

    @Test
    fun everyMessageSurvivesTheWireBitForBit() {
        val state = Rules.newMatch(77L)
        state.x[4] = Math.nextUp(1.0 / 3.0)
        state.y[4] = -0.0
        state.pocketed[9] = true
        state.due[1] = 2
        val back = assertNotNullAnd(Protocol.decode(Protocol.encode(Msg.Result(state.toDto(), state.hash()))))
        back as Msg.Result
        val restored = assertNotNullAnd(back.state.toState())
        assertEquals(state.hash(), restored.hash())
        assertEquals(state.x[4].toRawBits(), restored.x[4].toRawBits())
        assertEquals((-0.0).toRawBits(), restored.y[4].toRawBits())

        val shot = Protocol.decode(Protocol.encode(Msg.Shot(1, 2, 3L, Long.MIN_VALUE, Long.MAX_VALUE))) as Msg.Shot
        assertEquals(Long.MIN_VALUE, shot.vx)
        assertEquals(Long.MAX_VALUE, shot.vy)
        assertTrue(Protocol.decode(Protocol.encode(Msg.Aim(1, 0, 1L, 2L, 3L, true))) is Msg.Aim)
        assertTrue(Protocol.decode(Protocol.encode(Msg.Sync(state.toDto(), 5L, true))) is Msg.Sync)
        assertTrue(Protocol.decode(Protocol.encode(Msg.Rematch(4))) is Msg.Rematch)

        assertEquals(state.hash(), assertNotNullAnd(Protocol.decodeState(Protocol.encodeState(state))).hash())
    }

    @Test
    fun garbageFromTheNetworkIsIgnored() {
        assertNull(Protocol.decode("not json".encodeToByteArray()))
        assertNull(Protocol.decode("""{"t":"nonsense"}""".encodeToByteArray()))
        assertNull(Protocol.decode(ByteArray(0)))

        // A state with the wrong number of coins.
        val dto = Rules.newMatch(1L).toDto()
        val text = Protocol.encodeState(Rules.newMatch(1L)).replace("\"x\":[", "\"x\":[1,")
        assertNull(Protocol.decodeState(text))
        assertNotNull(dto.toState())

        // Coins that are nowhere on the board, or nowhere at all.
        for (bad in listOf(1.0e6, Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY)) {
            val odd = Rules.newMatch(1L)
            odd.y[7] = bad
            assertNull("accepted a coin at $bad", odd.toDto().toState())
        }

        val t = Table()
        t.connect()
        t.host.onMessage("garbage".encodeToByteArray())
        assertTrue(t.host.synced)

        // An aim that could not be drawn is dropped; the guest is watching the host aim.
        val s = t.guest.state
        for (bad in listOf(Double.NaN, Double.POSITIVE_INFINITY, 1.0e9)) {
            t.guest.onMessage(Protocol.encode(Msg.Aim(s.board, s.turn, bad.toRawBits(), 0.0.toRawBits(), 100.0.toRawBits(), true)))
            t.guest.onMessage(Protocol.encode(Msg.Aim(s.board, s.turn, 0.0.toRawBits(), bad.toRawBits(), 100.0.toRawBits(), true)))
            assertNull("kept an aim with $bad in it", t.guest.remoteAim)
        }
        t.guest.onMessage(Protocol.encode(Msg.Aim(s.board, s.turn, 3.0.toRawBits(), 0.0.toRawBits(), 100.0.toRawBits(), true)))
        assertNotNull(t.guest.remoteAim)
    }

    /**
     * A change to the simulation makes the same shot land differently, so two
     * devices on different versions must not start. An older build's sync
     * carries no version at all and has to read as the first one.
     */
    @Test
    fun devicesOnDifferentVersionsOfTheSimulationDoNotPlay() {
        val link = MemoryLink()
        val host = MatchSession(SEAT_HOST, isHost = true, Rules.newMatch(9L), link.a, simVersion = 2)
        val guest = MatchSession(SEAT_GUEST, isHost = false, Rules.newMatch(0L), link.b, simVersion = 1)
        link.a.connect()
        link.b.connect()
        link.pump()
        assertTrue(host.versionMismatch)
        assertTrue(guest.versionMismatch)
        assertFalse(host.synced)
        assertFalse(guest.synced)
        assertFalse(host.canShoot())
        // The guest never took the host's match.
        assertEquals(0L, guest.state.matchId)

        // A shot sent regardless is turned away.
        guest.onMessage(Protocol.encode(Msg.Shot(1, 0, 0.0.toRawBits(), 0.0.toRawBits(), 120.0.toRawBits())))
        assertFalse(guest.isRolling)

        // The flag goes with the connection, ready for a matching device.
        link.drop()
        assertFalse(host.versionMismatch)

        // What a build from before versions existed sends.
        val old = Protocol.encode(Msg.Sync(Rules.newMatch(9L).toDto(), Rules.newMatch(9L).hash(), false)).decodeToString()
        assertFalse("version 1 is the default and should not be written", old.contains("\"v\""))
        assertEquals(1, (Protocol.decode(old.encodeToByteArray()) as Msg.Sync).v)
        val current = Protocol.encode(Msg.Sync(Rules.newMatch(9L).toDto(), 1L, false, v = 2)).decodeToString()
        assertEquals(2, (Protocol.decode(current.encodeToByteArray()) as Msg.Sync).v)
    }

    /** Counts the times a host session says the caller may keep the seat. */
    private class Seats : MatchSession.Listener {
        var given = 0
        override fun onPeerSeated() {
            given++
        }
    }

    @Test
    fun namesCrossOnConnectingAndAreCleaned() {
        val link = MemoryLink()
        val host = MatchSession(SEAT_HOST, isHost = true, Rules.newMatch(5L), link.a, localName = "  Meera  ")
        val guest = MatchSession(SEAT_GUEST, isHost = false, Rules.newMatch(0L), link.b, localName = "A\u202Enna\nWWWWWWWWWWWWWWWW")
        assertEquals("", host.peerName)
        link.a.connect()
        link.b.connect()
        link.pump()
        assertEquals("Meera", guest.peerName)
        // The direction override and the line break are gone, and it is cut to length.
        assertEquals("AnnaWWWWWWWW", host.peerName)

        // A build from before names existed sends none.
        val old = Protocol.encode(Msg.Sync(Rules.newMatch(5L).toDto(), 1L, false, v = 3)).decodeToString()
        assertFalse(old.contains("name") || old.contains("caps"))
        assertEquals("", (Protocol.decode(old.encodeToByteArray()) as Msg.Sync).name)
    }

    @Test
    fun leavingTellsTheOtherPlayerWhoStopsWaiting() {
        val t = Table()
        t.connect()
        t.play(Rng(3))
        assertFalse(t.host.peerLeft)

        t.guest.leave()
        t.link.b.close()
        t.link.pump()
        assertTrue("the host was not told", t.host.peerLeft)
        assertFalse(t.host.connected)
        assertFalse(t.host.canShoot())

        // The same player joining again with the invite takes the game up where it was.
        val back = MatchSession(SEAT_GUEST, isHost = false, Rules.newMatch(0L), t.link.b)
        t.link.b.connect()
        t.link.restore()
        t.link.pump()
        assertFalse(t.host.peerLeft)
        assertEquals(t.host.state.hash(), back.state.hash())
        assertEquals(1, back.state.turn)
    }

    @Test
    fun theSeatGoesOnlyToACallerWhoCanPlayThisGame() {
        // A different version of the simulation: no seat.
        val link = MemoryLink()
        val seats = Seats()
        val host = MatchSession(SEAT_HOST, isHost = true, Rules.newMatch(9L), link.a, simVersion = 2)
        host.listener = seats
        MatchSession(SEAT_GUEST, isHost = false, Rules.newMatch(0L), link.b, simVersion = 1)
        link.a.connect()
        link.b.connect()
        link.pump()
        assertEquals(0, seats.given)

        // The same version: the seat is theirs, and again each time they come back.
        val t = Table()
        val given = Seats()
        t.host.listener = given
        t.connect()
        assertEquals(1, given.given)
        t.link.drop()
        t.link.restore()
        t.link.pump()
        assertEquals(2, given.given)
    }

    @Test
    fun aCallerStillHoldingAnotherGameIsToldItIsOver() {
        val link = MemoryLink()
        val seats = Seats()
        // The host left the game the guest remembers and has started another.
        val host = MatchSession(SEAT_HOST, isHost = true, Rules.newMatch(77L), link.a)
        host.listener = seats
        val stale = Rules.newMatch(42L).also { it.turn = 6 }
        val guest = MatchSession(SEAT_GUEST, isHost = false, stale, link.b)
        link.a.connect()
        link.b.connect()
        link.pump()

        assertEquals("the stale caller took the seat", 0, seats.given)
        assertFalse(host.synced)
        assertTrue("the guest was not told", guest.peerLeft)
        assertEquals("the guest swapped its game for the host's new one", 42L, guest.state.matchId)
        assertFalse(guest.canShoot())
        // The host hung up on them, so the line is free for whoever was really invited.
        assertFalse(host.connected)
    }

    @Test
    fun beingTurnedAwayFromAFullGameIsRemembered() {
        val link = MemoryLink()
        val guest = MatchSession(SEAT_GUEST, isHost = false, Rules.newMatch(0L), link.b)
        link.a.connect()
        link.b.connect()
        guest.onMessage(Protocol.encode(Msg.Refused(Refusal.FULL)))
        assertTrue(guest.refused)
        assertFalse(guest.peerLeft)
        guest.askAgain()
        assertFalse(guest.refused)

        guest.onMessage(Protocol.encode(Msg.Refused(Refusal.ENDED)))
        assertTrue(guest.peerLeft)

        // A reason from a later version of the app is not one this build knows, and is dropped whole.
        assertNull(Protocol.decode("""{"t":"refused","why":"SOMETHING_NEW"}""".encodeToByteArray()))
        // So is a kind of message it has never heard of.
        assertNull(Protocol.decode("""{"t":"say","text":"hello"}""".encodeToByteArray()))
    }

    private fun <T : Any> assertNotNullAnd(value: T?): T {
        assertNotNull(value)
        return value!!
    }
}
