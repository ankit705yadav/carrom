package carrom.peer

import carrom.core.match.Bot
import carrom.core.match.ChatLine
import carrom.core.match.MatchSession
import carrom.core.match.Rng
import carrom.core.match.ShotInput
import carrom.core.match.Talk
import carrom.core.net.Emoji
import carrom.core.net.Msg
import carrom.core.net.Protocol
import carrom.core.net.Refusal
import carrom.core.rules.Rules
import carrom.core.rules.SEAT_GUEST
import carrom.core.rules.SEAT_HOST
import carrom.core.sim.SIM_VERSION
import carrom.core.sim.STEPS_PER_SECOND
import carrom.net.IrohTransport
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.zip.CRC32
import kotlin.random.Random
import kotlin.system.exitProcess

/**
 * A carrom player with no screen, for testing network play from a terminal.
 * It speaks the same protocol as the app over the same transport, takes its
 * turns with the same shot picker the app's automatic check uses, and prints
 * the turn number and board hash after every shot so the two sides can be
 * compared line by line.
 *
 *     peer host [--shots N] [--board B] [--seed S] [--rematch] [--realtime]
 *     peer join <invite> [--shots N] [--board B] [--seed S] [--rematch] [--realtime]
 *
 * It plays its turns until board B (default 1) has had N shots, then waits.
 * With --realtime it behaves like a phone: it lines each shot up for a
 * second, sending its aim as it goes, and lets shots roll at their real speed
 * instead of working them out at once.
 * Typing `shots N` or `board B` on its input moves the stopping point,
 * `leave` leaves the game as a player does, saying so first, `free` (host)
 * lets somebody else take the other seat, and `quit` ends it without a word.
 *
 * With `--say WORDS` it says them after each of its shots, while the board is
 * still moving, with `--react N` it pulls face N (from 0) then, and with
 * `--note FILE` it sends the voice note in FILE after its first. Typing
 * `say WORDS`, `react N` or `note FILE` does the same once. Whatever either
 * player says is printed with who said it, so the two sides can be compared.
 *
 * `--name N` is what it calls itself. `--key-file F` keeps its identity in F,
 * so that it is the same player the next time it is started.
 * `--sim-version N` makes it claim to run version N of the simulation, to see
 * how the app treats a player on a different build.
 */
fun main(args: Array<String>) {
    val command = args.firstOrNull()
    val invite = if (command == "join") args.getOrNull(1) ?: usage() else null
    if (command != "host" && command != "join") usage()
    val options = args.drop(if (command == "join") 2 else 1)
    fun option(name: String): String? = options.indexOf(name).takeIf { it >= 0 }?.let { options.getOrNull(it + 1) }

    val player = Player(
        hosting = command == "host",
        invite = invite,
        stopBoard = option("--board")?.toInt() ?: 1,
        stopTurn = option("--shots")?.toInt() ?: 10,
        seed = option("--seed")?.toLong() ?: 1L,
        rematch = "--rematch" in options,
        realtime = "--realtime" in options,
        simVersion = option("--sim-version")?.toInt() ?: SIM_VERSION,
        name = option("--name") ?: "Computer",
        key = keyFrom(option("--key-file")),
        words = option("--say"),
        face = option("--react")?.toInt()?.let { Emoji.OLD.getOrNull(it) ?: usage() },
        note = option("--note")?.let { File(it).readBytes() },
    )
    player.start()
    while (true) {
        val line = readlnOrNull()?.trim() ?: break
        val words = line.split(' ')
        when (words[0]) {
            "shots" -> words.getOrNull(1)?.toIntOrNull()?.let { player.moveStop(turn = it) }
            "board" -> words.getOrNull(1)?.toIntOrNull()?.let { player.moveStop(board = it) }
            "say" -> player.speak(line.removePrefix("say").trim())
            "react" -> words.getOrNull(1)?.toIntOrNull()?.let(Emoji.OLD::getOrNull)?.let(player::react)
            "note" -> words.getOrNull(1)?.let(::File)?.takeIf { it.exists() }?.let { player.note(it.readBytes()) }
            "free" -> player.free()
            "leave" -> {
                player.leave()
                exitProcess(0)
            }
            "quit" -> break
        }
    }
    if (options.contains("--stay")) Thread.currentThread().join()
    player.stop()
    exitProcess(0)
}

private fun usage(): Nothing {
    System.err.println(
        "usage: peer host|join <invite> [--shots N] [--board B] [--seed S] [--rematch] [--realtime] [--stay] " +
            "[--name N] [--key-file F] [--sim-version N] [--say WORDS] [--react N] [--note FILE]",
    )
    exitProcess(2)
}

/** The key in [path], made and written there if it is not. Without a path, a new one every time. */
private fun keyFrom(path: String?): ByteArray {
    path ?: return IrohTransport.newSecretKey()
    val file = File(path)
    if (file.length() == 32L) return file.readBytes()
    return IrohTransport.newSecretKey().also { file.writeBytes(it) }
}

private fun say(line: String) {
    println("CARROM_TEST $line")
    System.out.flush()
}

private class Player(
    hosting: Boolean,
    invite: String?,
    @Volatile private var stopBoard: Int,
    @Volatile private var stopTurn: Int,
    seed: Long,
    private val rematch: Boolean,
    private val realtime: Boolean,
    simVersion: Int,
    name: String,
    key: ByteArray,
    private val words: String?,
    private val face: String?,
    private var note: ByteArray?,
) {
    // Everything that touches the session runs on this one thread.
    private val table = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "table").apply { isDaemon = true } }
    private val rng = Rng(seed)

    private val transport = IrohTransport(
        IrohTransport.Config(
            key,
            if (hosting) IrohTransport.Role.HOST else IrohTransport.Role.JOIN,
            invite = invite,
            seatTaken = Protocol.encode(Msg.Refused(Refusal.FULL)),
        ),
        table,
    ) { say("log $it") }

    private val session = MatchSession(
        localSeat = if (hosting) SEAT_HOST else SEAT_GUEST,
        isHost = hosting,
        initial = Rules.newMatch(if (hosting) Random.nextLong(1, Long.MAX_VALUE) else 0L),
        transport = transport,
        simVersion = simVersion,
        localName = name,
    )

    private var saidTicket: String? = null
    private var saidStatus: String? = null
    private var saidHash = 0L
    private var saidSynced = false
    private var saidEvents = ""
    private val hosting = hosting
    private var settledAt = System.nanoTime()
    private var lastTick = System.nanoTime()
    private var carry = 0L
    private var lining: ShotInput? = null
    private var liningSince = 0L
    private var ticks = 0
    private var saidSoFar = 0

    fun start() {
        session.listener = object : MatchSession.Listener {
            override fun onChanged() {
                settledAt = System.nanoTime()
                reportState()
            }

            override fun onPeerSeated() = transport.giveSeat()

            override fun onShotStarted(shooter: Int) {
                if (session.state.seatOf(shooter) == session.localSeat) chatter()
            }
        }
        session.talk.listener = object : Talk.Listener {
            override fun onSaid(line: ChatLine) {
                say("said seat=${seatOf(line.mine)} ref=${line.ref} text=${line.text}")
                session.talk.soundOf(line)?.let { say("noted seat=${seatOf(line.mine)} ref=${line.ref} ms=${line.note} sum=${CRC32().apply { update(it) }.value}") }
            }

            override fun onRecalled() = say("recalled refs=${session.talk.chat.joinToString(",") { it.ref.toString() }}")

            override fun onReacted(mine: Boolean, emoji: String) = say("reacted seat=${seatOf(mine)} emoji=$emoji")
        }
        table.execute { transport.connect() }
        table.scheduleWithFixedDelay(::tick, 20, 20, TimeUnit.MILLISECONDS)
    }

    fun moveStop(board: Int = stopBoard, turn: Int = stopTurn) {
        stopBoard = board
        stopTurn = turn
        say("stop board=$board turn=$turn")
    }

    fun stop() {
        table.execute { transport.close() }
        table.shutdown()
        table.awaitTermination(3, TimeUnit.SECONDS)
    }

    /** Say goodbye, and give it time to arrive. */
    fun leave() {
        table.execute {
            session.leave()
            transport.close()
        }
        Thread.sleep(2_500)
    }

    private fun seatOf(mine: Boolean): Int = if (mine == hosting) SEAT_HOST else SEAT_GUEST

    /** What it was told to talk about while its shot rolls. */
    private fun chatter() {
        words?.let { if (!session.talk.say("$it ${++saidSoFar}")) say("not said") }
        face?.let { if (!session.talk.react(it)) say("not said") }
        note?.let { if (!session.talk.speak(it)) say("not said") }
        note = null
    }

    fun speak(text: String) = table.execute { if (!session.talk.say(text)) say("not said") }

    fun react(emoji: String) = table.execute { if (!session.talk.react(emoji)) say("not said") }

    fun note(sound: ByteArray) = table.execute { if (!session.talk.speak(sound)) say("not said") }

    fun free() {
        table.execute {
            transport.freeSeat()
            session.forgetPeer()
        }
    }

    private fun tick() {
        try {
            report()
            val now = System.nanoTime()
            val elapsed = now - lastTick
            lastTick = now
            ticks++
            if (session.isRolling) {
                if (realtime) {
                    // Roll at the speed a screen would show it, faster if the opponent has played on.
                    carry += elapsed
                    val steps = (carry * STEPS_PER_SECOND / 1_000_000_000L).toInt()
                    carry -= steps * 1_000_000_000L / STEPS_PER_SECOND
                    session.advance(if (session.isBehind) steps * 4 else steps)
                } else {
                    session.finishShot()
                }
                return
            }
            carry = 0L
            val state = session.state
            if (state.isOver) {
                if (rematch && state.board < stopBoard && !session.localWantsRematch && session.connected && session.synced) {
                    session.requestRematch()
                }
                return
            }
            val wanted = state.board < stopBoard || (state.board == stopBoard && state.turn < stopTurn)
            val rested = System.nanoTime() - settledAt > 300_000_000L
            if (!(wanted && rested && session.canShoot())) {
                lining = null
                return
            }
            if (!realtime) {
                val shot = Bot.bestShot(state, rng, tries = 6)
                session.shoot(shot.strikerX, shot.vx, shot.vy)
                return
            }
            // Pull back over a second, as a person would, then let go.
            val shot = lining ?: Bot.bestShot(state, rng, tries = 6).also {
                lining = it
                liningSince = now
            }
            val pulled = (now - liningSince) / 1_000_000_000.0
            if (pulled < 1.0) {
                if (ticks % 3 == 0) session.aim(shot.strikerX, shot.vx * pulled, shot.vy * pulled, pulling = true)
            } else {
                lining = null
                session.shoot(shot.strikerX, shot.vx, shot.vy)
            }
        } catch (t: Throwable) {
            say("error $t")
        }
    }

    private fun report() {
        val ticket = transport.ticket.value
        if (ticket != null && ticket != saidTicket) {
            saidTicket = ticket
            say("ticket=$ticket")
        }
        val status = transport.status.value.toString()
        if (status != saidStatus) {
            saidStatus = status
            say("status=$status")
        }
        reportState()
    }

    /** Called on every change, so no settled board is missed however fast the next shot follows. */
    private fun reportState() {
        val events = "left=${session.peerLeft} refused=${session.refused} mismatch=${session.versionMismatch} " +
            "seat=${if (hosting) transport.seat.value != null else null} name=${session.peerName}"
        if (events != saidEvents) {
            saidEvents = events
            say("peer $events")
        }
        val synced = session.connected && session.synced
        if (session.isRolling || !synced) {
            if (!synced) saidSynced = false
            return
        }
        val state = session.state
        val hash = state.hash()
        if (!saidSynced) {
            saidSynced = true
            say("synced board=${state.board} turn=${state.turn} hash=$hash")
        }
        if (hash != saidHash) {
            saidHash = hash
            say(
                "state board=${state.board} turn=${state.turn} hash=$hash desyncs=${session.desyncs} " +
                    "rejected=${session.rejectedShots} over=${state.isOver}",
            )
        }
    }
}
