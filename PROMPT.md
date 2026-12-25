# The prompt this app was built from

This is the brief that produced the first version of Carrom P2P, kept as it
was written apart from the details of the computer it was built on. The app
has moved on since: it now has a slider, measured physics, names, leaving,
and an updater, none of which are in here.

## Context

Build a native Android carrom game where two friends anywhere on the internet play each other phone to phone, and nobody runs or pays for a server. One player creates a game and shares an invite through any messaging app. The other pastes it and the two phones connect.

What "no servers" means for this build:

- Game data travels phone to phone, end-to-end encrypted.
- No backend code, database, accounts, Firebase or analytics.
- The connection uses iroh, a peer-to-peer library from n0. It depends on free public infrastructure that n0 runs:
  - **Address lookup**, so a phone can be found from its ID.
  - **Relay servers**, which help the phones reach each other directly, and carry the encrypted traffic when a direct path is impossible (about one network in ten, per iroh's docs).
- Known limit: the public relays are rate-limited, have no uptime guarantee, and n0 describes them as suitable for development and testing. That is fine for games between friends. A large public launch would need paid or self-hosted relays, so keep relay configuration in one place.

## Stack

- Kotlin, Jetpack Compose, Gradle Kotlin DSL, single activity, portrait only.
- Two modules. `:core` is pure Kotlin with no Android imports and holds simulation, rules, protocol and match flow. `:app` holds UI, drawing, input, audio, storage and the iroh transport.
- Networking: `computer.iroh:iroh` from Maven Central (2.0.0 at the time of writing). Read the current Kotlin docs, the API reference and the `hello-iroh-ffi` sample app before writing network code. The docs' install snippet lags behind the release, and 2.0.0 changed `EndpointOptions`.
- Write the physics by hand rather than using a physics library. The reason is determinism, explained below.
- No bundled art or audio files. Draw the board in code and synthesize short sound clips as PCM at startup. Give it an original look; do not copy the art of any existing carrom app.
- kotlinx.serialization for messages, with doubles encoded as raw 64-bit values so they round-trip exactly.
- JUnit for `:core`, instrumented tests for on-device checks.

Environment: an Android SDK with a recent platform and build-tools and an
NDK in case iroh has to be built from source, one emulator with room to make a
second, and a JDK that both the Android Gradle Plugin and iroh accept (iroh's
docs ask for 21 or newer), pinned in a project `mise.toml`. Gradle comes
through its wrapper.

## Step zero: prove the connection

This is the riskiest part, so do it before anything else. Build a throwaway app in which two devices exchange bytes over iroh.

- iroh's pages disagree on whether the Maven artifact ships Android native libraries. The Kotlin docs say Android requires building from source; the sample app says Maven Central alone is enough. Find out which is true. NDK 27 is installed if a source build is needed.
- Confirm bind, connect, send and receive between two emulators, and on an ARM64 phone if one is attached.
- Confirm the connection can be re-established after the app goes to the background and returns.
- If iroh cannot be made to work on Android within a reasonable effort, stop and report. The fallback is WebRTC data channels (`io.getstream:stream-webrtc-android`) with signaling over public MQTT brokers and public STUN servers, behind the same transport interface. Its cost is that there is no relay, so some pairs of phones on mobile data will not connect.

## Deterministic simulation (the part everything else depends on)

Carrom is turn-based, so the network only has to carry each shot, not the motion. Both phones run the same simulation from the same input and must land on exactly the same board.

- The simulation in `:core` has no clock, no randomness and no Android dependencies.
- Use `Double` throughout. Fixed timestep, with sub-steps small enough that the fastest striker cannot pass through a coin. Run until every body is below a rest speed, then set velocities to zero.
- Inside the stepped simulation use only `+ - * /` and `sqrt`. Those give bit-identical results on every device. `sin`, `cos`, `atan2`, `pow`, `hypot` and `exp` call the platform maths library and can differ between devices and Android versions.
- Turn aim angle and power into a velocity vector once, on the shooter's phone, and send the vector.
- Anything both players compute independently (starting layout, where a returned coin is placed) follows the same rule, or uses hard-coded coordinates.
- Always iterate bodies in list order.
- Model circle-to-circle collisions with mass and restitution, cushion bounces, sliding friction and pocket capture. Start from real proportions: 74 cm playing surface, 3.2 cm coins, 4.1 cm striker at about three times a coin's mass, 4.5 cm pockets. Tune for a powdered board: long glides and crisp hits.
- `hashState()` hashes the raw bits of all positions plus the rules state.

## Network play

Put the connection behind a small transport interface (connect, send, on message, on connected, on disconnected) with an iroh implementation in `:app` and an in-memory one in `:core` for tests.

- **Identity:** each install generates an iroh secret key once and stores it, so its endpoint ID stays the same across restarts.
- **Invite:** the host creates a ticket from its endpoint address and sends it as text through the Android share sheet. The joiner taps "Paste invite", which reads the clipboard. Also register a `carrom://join/<ticket>` deep link.
- **Framing:** one two-way stream carrying length-prefixed messages.
- **Roles:** the host is white and breaks; the joiner is black. Save the role with the match.

Messages, each carrying a turn number:

| Message | Sent by | Contents |
|---|---|---|
| `aim` | Player aiming, about 15 times a second | Striker position and aim vector, so the opponent watches the shot being lined up |
| `shot` | Shooter, on release | Striker position and velocity vector |
| `result` | Shooter, when their simulation comes to rest | Full settled state and its hash |
| `sync` | Both, on connect or reconnect | Turn number, hash, full state |
| `rematch` | Either | Request or accept a new board |

- The shooter simulates immediately. The receiver first validates the shot (it is that player's turn, the striker is on their baseline and not overlapping a coin, speed is within the maximum), then runs the same simulation and compares hashes with the shooter's `result`.
- On a mismatch, adopt the shooter's state and increment a desync counter shown in a debug overlay. The game carries on, and the counter reveals that determinism slipped.
- **Lifecycle:** Android tears down sockets when an app is in the background, and players will switch apps mid-game. Shut the endpoint down on background and bind again with the same key on foreground. The joiner redials with backoff, then both send `sync` and the higher turn number wins.
- Save the last settled state to storage after every turn. A killed app must come back to the same board.
- Connection states shown to the player: waiting for opponent, connecting, connected, opponent away, could not connect. The debug overlay also shows whether the path is direct or relayed.
- Permissions: `INTERNET` and `ACCESS_NETWORK_STATE` only.

## Rules (in `:core`, one pure module)

Standard two-player carrom, simplified where house rules differ:

- Nine white coins, nine black, one red queen, arranged in the centre. Players sit opposite and shoot from their own baseline. White breaks.
- Pocket one of your own coins and you shoot again. Otherwise the turn passes.
- Pocketing an opponent's coin leaves it down and counts for them.
- Queen: after pocketing it you must cover it by pocketing one of your own coins on the same shot or your next shot. If you fail, the queen returns to the centre.
- Striker pocketed is a foul: the turn ends, any of your coins pocketed on that shot come back, plus one penalty coin (owed later if you have none down yet).
- Pocketing your last coin while the queen is still on the board is a foul: that coin and one penalty coin come back.
- Returned coins go to the centre, or the nearest free spot from a fixed list of candidates.
- The board ends when a player has pocketed all nine with the queen covered. The winner scores one point per opponent coin left, plus three if they covered the queen. Offer a rematch with the break alternating, and keep a running tally for the session.

## Controls and feel

- Each player sees their own baseline at the bottom. Simulate in board coordinates and rotate the view 180 degrees for black.
- Draw with a Compose `Canvas` driven by a frame loop. Keep rendering separate from simulation: accumulate real time, step the simulation in fixed increments, interpolate for drawing.
- Drag the striker along the baseline, then pull back from it and release to shoot. Pull length sets power and a guide line shows direction.
- Sounds: coin clicks scaled by impact speed, cushion knocks, pocket drops, played with low latency. Short haptic tick when your turn starts.
- Keep the screen on during a game.
- Screens: Home (Create game, Join game, Pass and play on this phone), Lobby, Game (board, whose turn, coins down per side, queen status, connection indicator), Board over, How to play.

## Files to create

```
settings.gradle.kts, build.gradle.kts, gradle/libs.versions.toml, mise.toml
core/src/main/kotlin/.../sim/     Physics.kt, Constants.kt, StateHash.kt
core/src/main/kotlin/.../rules/   Rules.kt
core/src/main/kotlin/.../net/     Transport.kt, Protocol.kt, MemoryTransport.kt
core/src/main/kotlin/.../match/   MatchSession.kt    turn flow, validation, sync
core/src/test/kotlin/.../         SimDeterminismTest.kt, RulesTest.kt, ProtocolTest.kt
app/src/main/kotlin/.../net/      IrohTransport.kt
app/src/main/kotlin/.../game/     BoardCanvas.kt, AimInput.kt, GameLoop.kt
app/src/main/kotlin/.../audio/    Sfx.kt
app/src/main/kotlin/.../data/     IdentityStore.kt, MatchStore.kt
app/src/main/kotlin/.../ui/       Home, Lobby, Game, BoardOver, HowToPlay screens
app/src/androidTest/kotlin/.../   DeviceDeterminismTest.kt
scripts/two-device-test.sh
```

## Build order

0. Connection spike, as described above.
1. Project skeleton and the `:core` simulation with its determinism test passing. Then board, controls and free shooting on a device.
2. Rules and pass-and-play mode: a complete game with no network.
3. Network play: identity, invites, messages, roles.
4. Lifecycle and reconnect, connection states, sounds, haptics, visual polish.
5. Signed release APK (keystore kept out of version control) and a README covering install and how two people start a game.

## Verification

- **Determinism on the JVM:** a seeded sequence of 500 shots run twice gives the same hash after every shot, and the final hash matches a golden value committed to the repository.
- **Determinism on devices:** an instrumented test runs the same sequence on the x86_64 emulator, and on an ARM64 phone when one is attached. Both match the golden value. This is the test that proves the network design.
- **Rules:** unit tests for own coin continues the turn, queen covered and not covered, striker foul with and without a coin to give back, last coin with the queen on the board, board end and scoring.
- **Protocol:** two match sessions wired through the in-memory transport play a full board with matching hashes after every shot and a desync count of zero.
- **Two devices:** debug builds accept launch extras to host or join and to auto-play a seeded script, logging turn number and hash. `scripts/two-device-test.sh` drives two devices over adb, passes the ticket from the host's log to the joiner, and compares hashes over ten shots. It then sends one app to the background, brings it back, and confirms the same board.
- **Manual on real phones:** play one board with one phone on mobile data and one on Wi-Fi, then with both on mobile data. Note whether each connection was direct or relayed.
- Finish with a report of what passed and what could not be verified.

## Out of scope for now

Four-player teams, a computer opponent, matchmaking with strangers, accounts, leaderboards, chat, spectators, QR code invites, offline play over Bluetooth, iPhone, and a Play Store listing.
