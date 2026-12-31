# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

Carrom P2P: a two-player Android carrom game played phone to phone over [iroh](https://www.iroh.computer/), with no backend. `README.md` covers behaviour, building and signing in depth.

## Commands

Gradle needs JDK 21 or newer; `mise.toml` pins `temurin-25`. The machine default may be too new for Gradle, so set `JAVA_HOME` (for example `export JAVA_HOME=$(mise where java)`) if the build complains. There is no linter.

```
./gradlew :app:assembleDebug
./gradlew :app:assembleShrunk              # shaped like a release (R8), but debug-signed and answers test scripts
./gradlew :app:assembleRelease             # signed if keystore.properties exists
./gradlew :peer:installDist                # terminal player: peer/build/install/peer/bin/peer

./gradlew :core:test                       # physics, rules, protocol, talk
./gradlew :core:test --tests '*TalkTest.aVoiceNoteArrivesWhole'   # a single test
./gradlew :app:testDebugUnitTest           # painting, sound, motion, touch, lessons
./gradlew :app:connectedDebugAndroidTest   # the 500-shot determinism check on a device

scripts/two-device-test.sh [SERIAL [SERIAL2]]   # a real network game; options are at the top of the script
scripts/look.sh OUT_DIR [state…]                # screenshots of every UI state on one sheet
scripts/icon.sh                                 # repaint the icon from code
```

- `two-device-test.sh`: `PEER_HOSTS=1` reverses who hosts, `BUILD=shrunk` tests the R8 build, `PEER_FLAGS=--realtime` plays at phone speed. It clears the app's data on the device.
- After changing `app/keep.pro` or a dependency, run it with `BUILD=shrunk`: iroh and JNA are found by name at run time, so R8 mistakes appear only there.
- `*Proofs*` and `*SynthTest*` (with `--rerun`) leave PNGs in `app/build/look` and WAVs in `app/build/sound`.

## Architecture

Modules: `core` (pure Kotlin: simulation, rules, protocol, match flow), `net` (iroh transport, pure Kotlin), `app` (Android, Compose), `peer` (headless JVM player on the same `core` and `net`).

**Deterministic lockstep.** Only the shot (striker position and velocity) crosses the network; each phone simulates it, and the shooter then sends the settled board with its hash. On a mismatch the receiver adopts the shooter's board and counts a desync, which should always be zero. Therefore:

- Code in `core/sim`, and anything both phones compute independently, uses fixed steps, a fixed iteration order and only `+ - * /` and `sqrt`. No `sin`, `pow`, `hypot`, clocks or randomness.
- Any change to physics constants, `Physics.kt` or rules that alters outcomes requires raising `SIM_VERSION` in `Constants.kt` and copying the value the failing test prints into `DeterminismCheck.GOLDEN`. Different `SIM_VERSION`s refuse to play each other, so avoid this unless physics is the point of the change.

**Match and connection.** `MatchSession` (core) is one device's view of a match: it validates shots, runs the replay, and reconciles via `Msg.Sync` on every connect, where the higher turn wins. It talks to a `Transport`; `IrohTransport` is the real one and `MemoryLink` the in-process one, whose `pump`/`drop`/`restore` let tests decide when messages arrive and connections break. The host is the authority for the match and for who holds the other seat.

**Compatibility.** `Protocol.decode` returns null for unknown message types, so older builds ignore new ones. New `Sync` fields need defaults, and optional features are announced as bits in `Caps` and sent only if the other side has them.

**Talk.** `match/Talk.kt` (chat, reactions, voice notes) shares the connection but never touches the board. Lines are acknowledged by `ref`, resent after a reconnect and shown once. Voice notes go a few pieces at a time so that a shot is not held up. Nothing said is stored: a restarted phone asks the other with `Recall` and gets the lines back as `Past`, which must never be announced as new, and the sound of an old note only when it is tapped (`Fetch`). `forget()` keeps all of it from whoever takes a freed seat.

**App.** `AppViewModel` owns the current screen and one `GameController` per match. The controller joins session, transport, storage, sound and `Scene` (cosmetic motion only); `Talking` does the same for talk. Both are main-thread only, and Compose reads them through counters: `tick` for redrawing the board, `revision` for text. Matches are saved after every settled shot. The connection is released after a short grace period in the background and reopened on return.

**Painting.** There are no image assets except the generated icon. `look/` computes colour, height and shine per pixel under one lamp, up and to the left; the board is painted once off the main thread and cached. All colours live in `look/Dyes.kt`. `BoardTruthTest` checks the picture against simulation geometry, and `PaletteTest` enforces contrast (4.5:1 text, 3:1 marks) and colour-blind separation, so add new colour pairs there.

**Test hooks.** `TESTING` and `Showcase` exist in both `src/debug` and `src/release` (the release versions are inert); `shrunk` uses the debug ones. New UI states belong in the debug `Showcase.kt` and in the `STATES` list of `look.sh`. The app and `peer` both print `CARROM_TEST` lines that `two-device-test.sh` compares, so keep their formats identical.

## Releases

The in-app updater takes the newest GitHub release that carries exactly one `.apk`, and only a higher `versionCode`. Bump both `versionCode` and `versionName` in `app/build.gradle.kts`. Releases must be signed with the existing `release.jks`, or installed copies cannot update.
