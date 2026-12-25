# Carrom P2P

Two-player carrom for Android. Two friends anywhere on the internet play each
other phone to phone. There is no account, no backend and nothing to host.

- **Create game** makes an invite you send through any chat app.
- **Join game** takes the invite your friend sent.
- **Pass and play** puts both players on one phone.

## Install

The signed app is at `app/build/outputs/apk/release/app-release.apk` after a
release build (see below). Copy it to a phone and open it, or with the phone
attached:

```
adb install app/build/outputs/apk/release/app-release.apk
```

Android will ask you to allow installing from that source the first time.
It needs Android 8.0 or newer.

## Starting a game with a friend

1. One of you taps **Create game**, then **Share invite**, and sends the
   message through any chat app. Then go back to the game and leave it open.
2. The other copies that whole message, opens the app, taps **Join game** and
   then **Paste invite**.
3. The board appears on both phones. The player who created the game is white
   and shoots first. On each new board the other player breaks.

If either of you switches to another app, the game waits. A short look away
keeps the connection; after about 15 seconds the app lets go of it and
reconnects when you come back, which takes a few seconds. The board is saved
after every shot, so even if the app is closed it comes back to the same
position and the same score.

Tap the word **Connected** during a game to see whether the phones are talking
directly or through a relay, and whether any shot had to be repaired.

Both phones need the same version of the app. If they differ, the game says
so and does not start; see "Changing the physics" below for why.

## Playing a shot

- **Place the striker** with the slider under the board. Drag its thumb, or
  touch the rails to bring the thumb there. It will not rest on top of a coin
  that is sitting on your line, so it stops beside it.
- **Aim and shoot** by putting a finger anywhere on the board, dragging back
  the way a catapult pulls, and letting go. The striker leaves the opposite
  way. The further the drag, the harder the shot, and the finer the aim. A
  very short drag is a change of mind and shoots nothing.
- **The dotted line** runs to the first thing the striker will touch. From
  there a solid line shows the way the struck coin will leave, and a dashed
  one the way the striker comes off it, or off the cushion. The outline at
  the end of the dotted line turns red if the striker is heading into a
  pocket, which is a foul.

In pass and play each player has a slider on their own side of the board.

## What "no servers" means here

Shots travel from one phone to the other, encrypted end to end, using
[iroh](https://www.iroh.computer/). Nothing about a game is stored anywhere
but the two phones. Two pieces of public infrastructure, run by the iroh
project and free to use, help the phones find each other:

- an address lookup, so a phone can be found from the ID in the invite;
- relay servers, which introduce the two phones and carry the encrypted
  traffic for the pairs of networks where a direct link cannot be made.

Those public relays are rate-limited and come with no uptime promise. That is
fine for games between friends. Anything bigger should run its own relays;
the one place to change that is `bind()` in
`net/src/main/kotlin/carrom/net/IrohTransport.kt`.

## Building

You need the Android SDK (platform 37.2, build-tools 36 or newer) and JDK 21
or newer. The project pins JDK 25 in `mise.toml`; with [mise](https://mise.jdx.dev)
installed, `mise install` fetches it. Otherwise point `JAVA_HOME` at any JDK
from 21 up.

```
./gradlew :app:assembleDebug        # app/build/outputs/apk/debug/app-debug.apk
./gradlew :app:assembleRelease      # app/build/outputs/apk/release/app-release.apk
./gradlew :app:assembleRelease -PsplitAbis   # one smaller APK per processor type
```

Most of the download is iroh's native library, once per processor type. The
single APK is about 56 MB and runs on every supported device; the split ones
are about 30 MB each (`arm64-v8a` for nearly every phone).

### Signing

Release builds are signed with the key named in `keystore.properties` in the
project root. Neither that file nor the keystore is in version control.

```
storeFile=release.jks
storePassword=...
keyAlias=carrom
keyPassword=...
```

To make a key of your own:

```
keytool -genkeypair -keystore release.jks -storetype PKCS12 -alias carrom \
        -keyalg RSA -keysize 4096 -validity 10950 -dname "CN=Carrom P2P"
```

**Keep a copy of the keystore and its password somewhere safe.** Android only
installs an update over an existing copy of the app if both were signed with
the same key. Without `keystore.properties` the release build comes out
unsigned.

### Giving it your own name

The application ID is `app.carrom.p2p`. To change it, edit `namespace` and
`applicationId` in `app/build.gradle.kts`, move the sources under
`app/src/*/kotlin/app/carrom/p2p` to match, and change `PKG` in
`scripts/two-device-test.sh`. The name under the icon is `app_name` in
`app/src/main/res/values/strings.xml`.

## How it is put together

| Module | What is in it |
|---|---|
| `core` | Plain Kotlin, no Android. The physics, the rules, the messages, and the turn-by-turn flow of a match. |
| `net` | The connection between two players, on top of iroh. Plain Kotlin, so it runs on a computer too. |
| `app` | The Android app: screens, drawing, touch, sound, storage. |
| `peer` | A player with no screen that runs in a terminal, for testing network play. |

Only the shot crosses the network: where the striker was and the velocity it
left with. Each phone works out the rest for itself, so the two simulations
have to agree to the last bit. To make that hold on every device the
simulation uses fixed time steps and nothing but addition, subtraction,
multiplication, division and square root, which every processor computes
identically. After each shot the shooter sends the settled board with a hash
of it; if the other phone's board ever differs it takes the shooter's, and
counts a repair. In testing the count has stayed at zero.

### Changing the physics

How the board behaves is set by a handful of numbers in
`core/src/main/kotlin/carrom/core/sim/Constants.kt`: `FRICTION` for how far
things glide, `CUSHION_RESTITUTION` and `CUSHION_FRICTION` for how they come
off a cushion, `COIN_RESTITUTION` for coin against coin, `POCKET_RADIUS` for
how forgiving the pockets are, and `MAX_SHOT_SPEED`.

Change any of them, or anything in `Physics.kt`, and the same shot lands
somewhere else. Two phones on either side of such a change would disagree
about every shot, so when you make one:

1. raise `SIM_VERSION` in `Constants.kt`, which makes phones on different
   versions refuse to play each other instead of quietly repairing every shot;
2. run `./gradlew :core:test` and copy the new value it prints into
   `DeterminismCheck.GOLDEN`;
3. install the new build on both phones.

`PhysicsTest` holds the board to numbers a player would recognise: a
full-power striker crosses the board about three and a half times, a coin
comes off a cushion near the angle it arrived at, a struck coin leaves along
the line between the two centres at the moment they touch, and the aim line
agrees with what the simulation then does.

## Tests

```
./gradlew :core:test                       # physics, rules and protocol, on this computer
./gradlew :app:testDebugUnitTest           # which finger position a shot is taken from
./gradlew :app:connectedDebugAndroidTest   # the same 500 shots, on an attached device
scripts/two-device-test.sh                 # a real network game; see the top of the script
```

- **`:core:test`** plays 500 seeded shots twice and compares every board, and
  compares the final result with a value stored in
  `core/src/main/kotlin/carrom/core/match/DeterminismCheck.kt`. If you change
  any physics constant or rule, that value changes: the failing test prints
  the new one to put there.
- **`:app:connectedDebugAndroidTest`** runs those same 500 shots on a phone or
  emulator and expects the same value. Run it on each new kind of device,
  ARM phones above all, since this is what network play rests on.
- **`scripts/two-device-test.sh`** plays a game over the real network between
  two devices, or between one device and the terminal player, and checks the
  boards match after every shot, through a spell in the background, and
  after the app is killed and restarted.

Debug builds accept launch options that make the app play by itself, which is
what the script uses:

```
adb shell am start -n app.carrom.p2p/.MainActivity --es test host --ei shots 10 --el seed 7
adb logcat -s CARROM_TEST
```

Release builds ignore them.

## Known limits

- The public relays can be slow or briefly unavailable. The game keeps
  retrying and says so on screen.
- A game belongs to the first friend who joins it. Anyone else who opens the
  same invite is told the game already has two players.
- An invite stays tied to the phone that made it. If you close a game and
  create a new one, a friend who still has the old game open will drop into
  the new one.
- Leaving a game does not tell the other player; their screen shows the
  opponent as away.
- Invite links (`carrom://join/...`) open the app where the chat app makes
  them tappable. Many do not, which is why copy and paste is the main route.
- Two players only. No computer opponent, no matchmaking with strangers.
