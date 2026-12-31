<img src="docs/icon.png" width="96" alt="">

# Carrom P2P

Two-player carrom for Android. Two friends anywhere on the internet play each
other phone to phone. There is no account, no backend and nothing to host.

<p>
<img src="docs/home.jpg" width="250" alt="The first screen: a racked board, and Create game, Join game and Pass and play">
<img src="docs/aim.jpg" width="250" alt="A game against a friend, with a shot being lined up">
<img src="docs/pass.jpg" width="250" alt="Two players sharing one phone, each with a slider on their own side">
</p>
<p>
<img src="docs/words.jpg" width="250" alt="What each player just said, on a slip of birch over their own tray">
<img src="docs/lines.jpg" width="250" alt="The quick lines open over a held Chat button, with one of them picked out">
<img src="docs/chat.jpg" width="250" alt="The chat open under the whole board, with words and a voice note">
</p>

- **Create game** makes an invite you send through any chat app.
- **Join game** takes the invite your friend sent.
- **Pass and play** puts both players on one phone.

## Install

Get the newest `carrom-p2p-*.apk` from
[Releases](https://github.com/ankit705yadav/carrom/releases/latest) on the
phone and open it. Android will ask you to allow installing from that source
the first time. It needs Android 8.0 or newer, and is a 13 MB download.

After that the app keeps itself up to date. Once a day, when it is opened
with no game on the table, it asks GitHub whether there is a newer release.
If there is, the first screen says so, and **Update** fetches it, checks its
size and checksum against what GitHub published, and hands it to Android,
which asks you before installing. Only that one question is sent, with
nothing about you or your games. **Settings** can turn the daily look off,
or look right now.

## Starting a game with a friend

1. One of you taps **Create game**, then **Share invite**, and sends the
   message through any chat app. Then go back to the game and leave it open.
   For a friend beside you, tap **Show code** instead.
2. The other taps the link in the message, or points their phone's camera at
   the code. If the link does nothing, they copy the whole message, open the
   app, tap **Join game** and then **Paste invite**.
3. The board appears on both phones. The player who created the game is white
   and shoots first. On each new board the other player breaks.

Before your first game with a friend the app asks what to call you. That
name is shown on your friend's side of the table and goes nowhere else.

If either of you switches to another app, the game waits. A short look away
keeps the connection; after about 15 seconds the app lets go of it and
reconnects when you come back, which takes a few seconds. The board is saved
after every shot, so even if the app is closed it comes back to the same
position and the same score.

Tap the word **Connected** during a game to see whether the phones are talking
directly or through a relay, and whether any shot had to be repaired.

**Leave** ends the game for you and tells your friend, who sees that you
left instead of waiting. The player who created the game can then tap **Let
someone else join**, and whoever comes with the invite takes the other seat
with the board and the score as they stand. The same button appears when a
friend has been away for a while, for the case where they had to install the
app again and are no longer the phone the game remembers.

Both phones need to work shots out the same way. If their versions do not,
the game says so and does not start; see "Changing the physics" below for
why. **Settings** also says whether this particular phone gets the same
answers as every other, by trying 500 fixed shots.

## Playing a shot

- **Place the striker** with the slider under the board. Drag its thumb, or
  touch the rails to bring the thumb there. It will not rest on top of a coin
  that is sitting on your line, so it stops beside it.
- **Aim and shoot** by putting a finger anywhere on the board, dragging back
  the way a catapult pulls, and letting go. The striker leaves the opposite
  way. The further the drag, the harder the shot, and the finer the aim. A
  very short drag is a change of mind and shoots nothing.
- **Or shoot from the slider:** keep the finger that placed the striker
  down and pull it away from the board. Once it leaves the slider it aims and
  shoots the same way.
- **The dotted line** shows the first stretch of the striker's path, longer
  for a harder shot.

In pass and play each player has a slider on their own side of the board.

## Talking during a game

Along the bottom of a game with a friend are a face, the chat and a
microphone. None of it stops the game or waits for a turn.

- **React** shows one of six emoji over your tray on both phones. Tap to
  choose one, or hold, slide to it and let go. **Settings** changes which six,
  to any emoji there is.
- **Chat** opens by a tap. Hold it instead and the lines you say most come up over your
  finger ("Kya shot tha!", "Ek aur board?" and so on): slide to one and let
  go, and it is said. **Settings** changes, removes or adds to them, up to ten.
- **The microphone** records for as long as you hold it, up to 15 seconds,
  and sends when you let go. Slide to the left first to throw the recording
  away. The first time, Android asks whether the app may use the microphone;
  nothing else needs it, and everything else works without.

What you say goes straight to your friend's phone like the shots do. Each
phone keeps the last 40 lines while the game is open and writes none of them
down. A phone whose app was closed gets them back from the other one when it
returns; once both have been closed they are gone. The sound of an old voice
note stays on the other phone until you tap the note. Something said just as
the connection drops is sent again when it is back.

With the chat open the whole board stays in view above it, only to be
watched: close the chat to shoot. While you write, the keyboard needs the
room, and the top of the chat says when it is your turn.

In your first game a hand shows how to hold **React** and **Chat**, while
your friend is lining up. Do it once, or tap **Got it**, and it is not shown
again.

A voice note from your friend plays as it arrives, unless the phone is on
silent; **Settings** can make them wait to be tapped. If your friend has a
version from before 0.6.0 the two of you can still play, but not talk. A
0.6.0 does everything but give the chat back to a phone that was closed.

## The rules, and settings

**How to play**, on the first screen, has the rules, with four small boards
that each play one of them: a break, a coin of your own, the queen and her
cover, and a foul. **Settings** turns the sounds and the buzzing off, and so
does the loudspeaker at the top of a game.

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
./gradlew :app:assembleShrunk       # the release as it is shrunk, but answering the test scripts
./gradlew :app:assembleRelease -PsplitAbis          # one smaller APK per processor type
./gradlew :app:assembleRelease -PasVersion=0.2.9    # this code calling itself older, to try the updater
```

Most of the download is iroh's native library, once per processor type. The
release is about 13 MB and runs on every phone: it carries the library for
`arm64-v8a` and `armeabi-v7a`, compressed, and leaves out the emulator's
`x86_64`, which only the debug and shrunk builds have. Unused code is
shrunk away; `app/keep.pro` lists what must survive because it is found by
name while the app runs. After changing that file, or a dependency, run the
network test against the shrunk build before trusting a release:

```
BUILD=shrunk scripts/two-device-test.sh
```

A release on GitHub carries exactly one `.apk`. The app updates itself from
the newest release that does, and only to a higher `versionCode`.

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
| `app` | The Android app: screens, painting, touch, sound, storage. |
| `peer` | A player with no screen that runs in a terminal, for testing network play. |

Only the shot crosses the network: where the striker was and the velocity it
left with. Each phone works out the rest for itself, so the two simulations
have to agree to the last bit. To make that hold on every device the
simulation uses fixed time steps and nothing but addition, subtraction,
multiplication, division and square root, which every processor computes
identically. After each shot the shooter sends the settled board with a hash
of it; if the other phone's board ever differs it takes the shooter's, and
counts a repair. In testing the count has stayed at zero.

Talk goes over the same connection and never touches the board
(`core/src/main/kotlin/carrom/core/match/Talk.kt`). Every line carries a
number its sender made up, and stays marked as on its way until the other
phone answers with that number; whatever was unanswered when a connection
dropped is sent again on the next one, and a phone that gets a line twice
shows it once. A voice note is AAC at 16 kHz, at most 96 KB, cut into pieces
of 6 KB of which no more than two are on the line at once, so a shot never
has to wait for a whole note to go by. What arrives is checked
before it is shown: the length and the characters of a line, the frames of a
note, and how much of either comes in how short a time. Each phone says in
its first message what it can do, so an older one is never sent what it has
no way to show.

### How it is painted

There are no pictures in the app apart from its icon, and that is made by
the same code. The board, the men, the table and the icon are worked out
pixel by pixel in `app/src/main/kotlin/app/carrom/p2p/look/`: every pixel is
given a colour, a height and a shine, and then one lamp, up and to the left,
is put over the lot. The slopes, the shadows and the glint are what make the
frame look lacquered and the pockets look deep; nothing is drawn to look
raised. The board is painted once for the size of the screen, away from the
main thread, and kept; while a shot rolls only the men are redrawn.

| File | What it paints |
|---|---|
| `Surface.kt` | the planes, the lamp, the shadows |
| `BoardPainter.kt` | the frame, the birch, the pockets and the markings, from the rules' own measurements |
| `Coins.kt` | white, black, the queen, the striker, their shadows, and the felt |
| `Dyes.kt` | the one list of colours |
| `Studio.kt` | makes the pictures off the main thread and keeps them |

`game/Scene.kt` is what moves besides the shot: a man dropping into a pocket
and going on to its tray, men coming back after a foul, the striker
returning to the line. None of it holds up play, and a phone with animations
turned off shows none of it.

Headings are set in [Teko](https://fonts.google.com/specimen/Teko), which is
shipped with the app under the SIL Open Font License
(`licenses/Teko-OFL.txt`).

To see a change to the painters without installing anything:

```
./gradlew :app:testDebugUnitTest --tests '*Proofs*' --rerun   # leaves PNGs in app/build/look
scripts/icon.sh                                               # repaints the icon and puts it in place
```

### What is heard and felt

Two coins meeting is a recording: four clicks of chips struck together, from
Casino Audio by [Kenney](https://kenney.nl), who gives his work to the public
domain (`licenses/Kenney-Casino-Audio-CC0.txt`). Each was cut to begin at the
click. They are played louder and a little higher for a harder hit, and
lower when the striker is one of the two, since it is three times the
weight.

Everything else is worked out, in `app/src/main/kotlin/app/carrom/p2p/audio/Synth.kt`,
from what the thing is made of: a coin against the frame, a coin over the
lip of a pocket and into the net, the flick of the nail, and a few notes on
wooden bars for the queen, a foul, your turn and the end of a board. The
notes keep to five that have no half step between them, so any that sound
together agree. A break makes dozens of contacts in a few frames, and only
the first three of a frame are played.

`Haptics.kt` is the hand's share: a tick when the striker is let go, firmer
for a harder shot, a soft one when a coin of your own goes down, two for a
foul, and one when the turn comes to you.

While somebody is speaking the game goes quiet: silent while a note is
recorded, and low while one is played.

The sounds can be listened to without the app:

```
./gradlew :app:testDebugUnitTest --tests '*SynthTest*' --rerun   # leaves WAVs in app/build/sound
```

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
full-power striker crosses the board about two and a half times, a coin
comes off a cushion near the angle it arrived at, a struck coin leaves along
the line between the two centres at the moment they touch, and the aim line
agrees with what the simulation then does.

## Tests

```
./gradlew :core:test                       # physics, rules and protocol, on this computer
./gradlew :app:testDebugUnitTest           # touch, motion, colours, sounds, lessons, and that what is painted is true
./gradlew :app:connectedDebugAndroidTest   # the same 500 shots, on an attached device
scripts/two-device-test.sh                 # a real network game; see the top of the script
scripts/look.sh OUT_DIR                    # every screen in every state, on one sheet
```

- **`:core:test`** plays 500 seeded shots twice and compares every board, and
  compares the final result with a value stored in
  `core/src/main/kotlin/carrom/core/match/DeterminismCheck.kt`. If you change
  any physics constant or rule, that value changes: the failing test prints
  the new one to put there.
- **`:app:connectedDebugAndroidTest`** runs those same 500 shots on a phone or
  emulator and expects the same value. Run it on each new kind of device,
  ARM phones above all, since this is what network play rests on.
- **`:app:testDebugUnitTest`** also measures every made sound (`SynthTest`:
  none clicks, clips, leans or is cut off, and the tune keeps to its scale)
  and plays each lesson of How to play through the real rules
  (`LessonTest`), so a lesson cannot show something a game would not do.
- **`TalkTest`**, in `:core:test`, cuts the connection after the first
  message of a conversation, then after the second, and so on to the end,
  and then again part way through putting it right. Wherever the cuts fall,
  both phones must end with everything that was said, once, in order. It does
  the same to a phone being told what was said before it was restarted.
- **`scripts/two-device-test.sh`** plays a game over the real network between
  two devices, or between one device and the terminal player, and checks the
  boards match after every shot, through a spell in the background, and
  after the app is killed and restarted. Both sides talk while the shots
  roll, and must have heard the same, voice notes to the byte, and the one
  that was killed must be told what was said before. It then checks that each side knows
  the other's name, that a third player is turned away, that leaving is
  heard, and that a new player can take a freed seat.

- **`:app:testDebugUnitTest`** includes `BoardTruthTest`, which looks at the
  finished picture of the board and checks that the pockets, cushions and
  baselines are where the simulation has them, and `PaletteTest`, which
  holds words to a contrast of 4.5 to 1 and marks to 3 to 1 and keeps the
  four kinds of men apart for people who see colour differently.
- **`scripts/look.sh`** opens the app stopped at about fifty chosen moments
  (aiming, a shot part way, a foul, a friend away, a board won) and
  photographs each, also on a small phone, on a tablet and with large text.
  The moments are staged in `app/src/debug/kotlin/app/carrom/p2p/Showcase.kt`
  with a second player in the same process, so no network is needed.

Debug and shrunk builds accept launch options that make the app play by
itself, which is what the script uses:

```
adb shell am start -n app.carrom.p2p/.MainActivity --es test host --ei shots 10 --el seed 7
adb logcat -s CARROM_TEST
```

A release does not contain the code that answers them.

`peer`, the player with no screen, speaks the same protocol from a terminal:
`peer host` or `peer join <invite>`, with `--name`, `--key-file` to stay the
same player between runs, and `--sim-version` to pose as another version.
`--say WORDS`, `--react N` and `--note FILE` make it talk while its shots
roll, and typing `say`, `react` or `note` does so once. Typing `leave` or `free` makes it leave the game or free the seat as a
player would. The top of `peer/src/main/kotlin/carrom/peer/Main.kt` has the
rest.

## Known limits

- The public relays can be slow or briefly unavailable. The game keeps
  retrying and says so on screen.
- A game belongs to the first friend who joins it with a version that can
  play. Anyone else who opens the same invite is told the game already has
  two players, until the host frees the seat.
- An invite stays tied to the phone that made it, so the same invite reaches
  whatever game that phone has open. A friend still holding a game the host
  has since left is told it is over, and can join the new one with the same
  invite.
- What was said is kept in memory only. A phone whose app was closed gets it
  back from the other, so if both are closed only the board comes back.
- Leaving tells the other player only if the two phones are connected at
  that moment. Otherwise they see their opponent as away.
- The app can only update itself from 0.3.0 on. Earlier versions have to be
  replaced by hand, once.
- An invite is a link to a page on
  [ankit705yadav.github.io](https://github.com/ankit705yadav/ankit705yadav.github.io).
  Android gives it straight to the app, because that site holds a file naming
  the app and the key it is signed with. An app signed with another key, such
  as a debug build, only gets the page, and its **Open the game** button. The
  invite itself is behind the `#` in the link, which a browser does not send,
  so the site never sees it. The older `carrom://join/...` links still work.
- Two players only. No computer opponent, no matchmaking with strangers.

## How it was made

`PROMPT.md` is the brief this app was first built from.

## Licence

MIT. See `LICENSE`. The typeface and the recordings keep their own, in
`licenses/`. The code for the camera is made with
[ZXing](https://github.com/zxing/zxing), under the Apache License 2.0.
