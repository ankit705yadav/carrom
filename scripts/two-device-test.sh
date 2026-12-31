#!/usr/bin/env bash
#
# Plays a real network game between two players that take their own turns,
# and checks that both ends hold exactly the same board after every shot.
#
#   scripts/two-device-test.sh                  the one attached device hosts, and a
#                                               player with no screen on this computer joins
#   scripts/two-device-test.sh SERIAL           the same, naming the device
#   scripts/two-device-test.sh HOST JOINER      two devices against each other
#   PEER_HOSTS=1 scripts/two-device-test.sh     the computer hosts, the device joins
#
# What it checks, in order:
#   1. the invite made on one side connects the other
#   2. SHOTS shots (default 10) leave the same board hash on both sides after every shot
#   3. each device is sent to the background for a few seconds: the connection stays up
#   4. each device is sent to the background for longer than the app keeps its
#      connection open (AWAY seconds, default 22): both sides reconnect and agree
#   5. each device's app is killed and started again: it comes back to the same board
#   6. MORE further shots (default 4) still match
#   7. each side knows the other's name
#   8. a third player with the same invite is told the game is full
#   9. the joiner leaves, and the host is told
#  10. the host frees the seat, and another player takes the game over as it stands
#
# Both sides talk all the while: words, faces and voice notes, sent while shots
# are rolling, some of them just as the other side is cut off. After steps 2, 5
# and 6 both must have heard the same, in the order it was said, sounds to the
# byte. TALK= (nothing) plays the same game in silence.
# PEER names another terminal player, such as one built from an older release,
# to see that the app still plays it; one from before 0.7.0 needs RECALL= as
# well, and one from before 0.6.0 TALK= too.
#
# PEER_FLAGS is handed to the player on this computer. `PEER_FLAGS=--realtime`
# makes it behave like a phone: it aims for a second before each shot and lets
# shots roll at their real speed.
#
# Devices are listed by `adb devices`. The debug build is installed on them
# and its saved game is cleared. Set SKIP_BUILD=1 to use what is already built.
# BUILD=shrunk tests the app as a release is built: shrunk and optimised, but
# still listening to this script. That one runs on the emulator too.

set -uo pipefail

ROOT=$(cd "$(dirname "$0")/.." && pwd)
ADB=${ADB:-$(command -v adb || echo "$HOME/Android/Sdk/platform-tools/adb")}
BUILD=${BUILD:-debug}
APK="$ROOT/app/build/outputs/apk/$BUILD/app-$BUILD.apk"
PEER=${PEER:-$ROOT/peer/build/install/peer/bin/peer}
PKG=app.carrom.p2p
SHOTS=${SHOTS:-10}
MORE=${MORE:-4}
AWAY=${AWAY:-22}
TALK=${TALK-yes}
RECALL=${RECALL-$TALK}
WORK=$(mktemp -d)
FAILED=0

say()  { printf '%s\n' "$*"; }
pass() { say "  ok    $*"; }
fail() { say "  FAIL  $*"; FAILED=1; }
die()  { say "error: $*"; cleanup; exit 2; }

cleanup() {
    [ -n "${PEER_PID:-}" ] && kill "$PEER_PID" 2>/dev/null
    [ -n "${THIRD_PID:-}" ] && kill "$THIRD_PID" 2>/dev/null
    exec 9>&- 2>/dev/null
    rm -rf "$WORK"
}
trap 'cleanup' EXIT

# ---------------------------------------------------------------- who plays

if [ $# -ge 2 ]; then
    HOST_SIDE="dev:$1"; JOIN_SIDE="dev:$2"
else
    SERIAL=${1:-$("$ADB" devices | awk 'NR>1 && $2=="device" {print $1}' | head -1)}
    [ -n "$SERIAL" ] || die "no device attached (see: adb devices)"
    if [ -n "${PEER_HOSTS:-}" ]; then HOST_SIDE="peer"; JOIN_SIDE="dev:$SERIAL"; else HOST_SIDE="dev:$SERIAL"; JOIN_SIDE="peer"; fi
fi

is_dev()  { [ "${1%%:*}" = "dev" ]; }
serial()  { printf '%s' "${1#dev:}"; }
name()    { if is_dev "$1"; then printf 'device %s' "$(serial "$1")"; else printf 'this computer'; fi; }

# The CARROM_TEST lines one side has written so far, oldest first.
lines() {
    if is_dev "$1"; then
        "$ADB" -s "$(serial "$1")" logcat -d -s CARROM_TEST:I 2>/dev/null | sed -n 's/.*CARROM_TEST: //p'
    else
        sed -n 's/^CARROM_TEST //p' "$WORK/peer.log" 2>/dev/null
    fi
}

# wait_for SIDE REGEX SECONDS
wait_for() {
    local end=$((SECONDS + $3))
    while [ $SECONDS -lt $end ]; do
        lines "$1" | grep -Eq "$2" && return 0
        sleep 1
    done
    return 1
}

count()      { lines "$1" | grep -c "^$2" ; }
last_synced() { lines "$1" | grep '^synced ' | tail -1 | sed 's/.*hash=//'; }
boards()     { lines "$1" | sed -n 's/^state board=\([0-9]*\) turn=\([0-9]*\) hash=\(-\{0,1\}[0-9]*\).*/\1 \2 \3/p' | sort -k1,1n -k2,2n -u; }
latest()     { lines "$1" | grep '^state ' | tail -1; }
path_of()    { lines "$1" | grep -o 'path=[a-z]* [0-9]*ms' | tail -1; }

start_app()  { local s=$1; shift; "$ADB" -s "$s" shell am start -n "$PKG/.MainActivity" "$@" >/dev/null 2>&1; }

# A side is done with a round when it has settled the given turn, or the board has ended.
reached() { wait_for "$1" "^state board=1 turn=$2 |^state .*over=true" "$3"; }

compare_boards() {
    boards "$HOST_SIDE" > "$WORK/host.boards"
    boards "$JOIN_SIDE" > "$WORK/join.boards"
    local shots; shots=$(grep -c . "$WORK/host.boards")
    if [ "$shots" -gt 1 ] && diff -q "$WORK/host.boards" "$WORK/join.boards" >/dev/null; then
        pass "$1: both sides hold the same board after each of $((shots - 1)) shots"
    else
        fail "$1: the two sides disagree"
        diff "$WORK/host.boards" "$WORK/join.boards" | head -20
    fi
    for side in "$HOST_SIDE" "$JOIN_SIDE"; do
        local line; line=$(latest "$side")
        case "$line" in
            *"desyncs=0 rejected=0"*) ;;
            *) fail "$(name "$side") reports a repair or a refused shot: $line" ;;
        esac
    done
}

# Six seconds of silence in the frames a recorder writes, 64 ms to a frame.
note_file() {
    local n
    for n in $(seq 93); do printf '\xff\xf1\x60\x40\x01\x7f\xfc\x01\x18\x20\x07'; done > "$1"
}
note_file "$WORK/note.aac"
PEER_TALK=()
[ -z "$TALK" ] || PEER_TALK=(--say "shot" --react 2 --note "$WORK/note.aac")

# talk_on SIDE say|react|speak WHAT: what is typed at a terminal player, or done to a phone.
# A phone records WHAT milliseconds from its microphone; a terminal player sends the file.
talk_on() {
    [ -n "$TALK" ] || return 0
    if is_dev "$1"; then
        start_app "$(serial "$1")" --es test "$2" --es text "$3"
    elif [ "$2" = speak ]; then
        echo "note $WORK/note.aac" >&9
    else
        echo "$2 $3" >&9
    fi
}

# What SEAT said, as SIDE has it, in order. A phone that was killed may be told a line again, so each counts once.
transcript() { lines "$1" | grep -E "^(said|noted) seat=$2 " | awk '!seen[$0]++'; }

compare_talk() {
    [ -n "$TALK" ] || return 0
    local end=$((SECONDS + 15)) seat same
    while :; do
        same=1
        for seat in 0 1; do
            transcript "$HOST_SIDE" $seat > "$WORK/host.said$seat"
            transcript "$JOIN_SIDE" $seat > "$WORK/join.said$seat"
            cmp -s "$WORK/host.said$seat" "$WORK/join.said$seat" && [ -s "$WORK/host.said$seat" ] || same=
        done
        [ -n "$same" ] && break
        [ $SECONDS -ge $end ] && break
        sleep 1
    done
    if [ -n "$same" ]; then
        pass "$1: both sides heard the same $(cat "$WORK"/host.said? | grep -c '^said') lines, $(cat "$WORK"/host.said? | grep -c '^noted') of them voice notes"
    else
        fail "$1: the two sides did not hear the same"
        for seat in 0 1; do diff "$WORK/host.said$seat" "$WORK/join.said$seat" | head -8; done
    fi
}

refs() { lines "$1" | sed -n 's/^said seat=[01] ref=\(-\{0,1\}[0-9]*\) .*/\1/p' | awk '!seen[$0]++'; }

# SIDE was closed and has started again: it must have been told, in order, everything in $WORK/before.refs.
expect_recall() {
    [ -n "$RECALL" ] || return 0
    if ! wait_for "$1" '^recalled ' 30; then fail "$(name "$1") was not told what had been said"; return; fi
    lines "$1" | sed -n 's/^recalled refs=//p' | tail -1 | tr ',' '\n' > "$WORK/recalled.refs"
    # The chat keeps the last 40. Lines meant for it while it was closed may be there already as well.
    tail -40 "$WORK/before.refs" > "$WORK/wanted.refs"
    grep -Fxf "$WORK/wanted.refs" "$WORK/recalled.refs" > "$WORK/both.refs"
    if [ -s "$WORK/wanted.refs" ] && cmp -s <(sort "$WORK/both.refs") <(sort "$WORK/wanted.refs"); then
        pass "it was told the $(grep -c . "$WORK/wanted.refs") lines said before it was closed"
    else
        fail "it was not told all that was said before"
        diff "$WORK/wanted.refs" "$WORK/recalled.refs" | head -8
    fi
}

# ------------------------------------------------------------------- set up

if [ -z "${SKIP_BUILD:-}" ]; then
    say "Building"
    (cd "$ROOT" && ./gradlew -q ":app:assemble$(printf '%s' "$BUILD" | sed 's/./\U&/')" :peer:installDist) || die "build failed"
fi
[ -f "$APK" ] || die "no $BUILD app at $APK"
[ -x "$PEER" ] || die "no command-line player at $PEER"

for side in "$HOST_SIDE" "$JOIN_SIDE"; do
    is_dev "$side" || continue
    s=$(serial "$side")
    "$ADB" -s "$s" get-state >/dev/null 2>&1 || die "device $s is not attached"
    # A build signed with another key cannot be installed over the one that is there.
    "$ADB" -s "$s" install -r "$APK" >/dev/null 2>&1 ||
        { "$ADB" -s "$s" uninstall "$PKG" >/dev/null 2>&1; "$ADB" -s "$s" install "$APK" >/dev/null; } ||
        die "could not install on $s"
    "$ADB" -s "$s" shell pm clear "$PKG" >/dev/null
    "$ADB" -s "$s" shell pm grant "$PKG" android.permission.RECORD_AUDIO
    "$ADB" -s "$s" logcat -c
    say "Installed on $s ($("$ADB" -s "$s" shell getprop ro.product.cpu.abi | tr -d '\r'), Android $("$ADB" -s "$s" shell getprop ro.build.version.release | tr -d '\r'))"
done

mkfifo "$WORK/peer.in"
exec 9<>"$WORK/peer.in"
: > "$WORK/peer.log"

# ----------------------------------------------------------- 1. the invite

say "1. Invite"
if is_dev "$HOST_SIDE"; then
    start_app "$(serial "$HOST_SIDE")" --es test host --ei shots "$SHOTS" --el seed 11
else
    "$PEER" host --shots "$SHOTS" --seed 11 --stay --name Computer "${PEER_TALK[@]}" ${PEER_FLAGS:-} < "$WORK/peer.in" > "$WORK/peer.log" 2>&1 &
    PEER_PID=$!
fi
wait_for "$HOST_SIDE" '^ticket=' 60 || die "$(name "$HOST_SIDE") never produced an invite (is it online?)"
TICKET=$(lines "$HOST_SIDE" | sed -n 's/^ticket=//p' | tail -1)
pass "$(name "$HOST_SIDE") made an invite (${#TICKET} characters)"

if is_dev "$JOIN_SIDE"; then
    start_app "$(serial "$JOIN_SIDE")" --es test join --es ticket "$TICKET" --ei shots "$SHOTS" --el seed 22
else
    "$PEER" join "$TICKET" --shots "$SHOTS" --seed 22 --stay --name Computer "${PEER_TALK[@]}" ${PEER_FLAGS:-} < "$WORK/peer.in" > "$WORK/peer.log" 2>&1 &
    PEER_PID=$!
fi
if wait_for "$JOIN_SIDE" '^synced ' 90 && wait_for "$HOST_SIDE" '^synced ' 30; then
    pass "$(name "$JOIN_SIDE") joined"
else
    die "the two sides never connected"
fi

# ------------------------------------------------------------- 2. ten shots

say "2. $SHOTS shots"
talk_on "$HOST_SIDE" say "ek aur board?"
talk_on "$JOIN_SIDE" speak 1800
talk_on "$HOST_SIDE" react 0
if reached "$HOST_SIDE" "$SHOTS" 180 && reached "$JOIN_SIDE" "$SHOTS" 30; then
    compare_boards "first $SHOTS shots"
else
    fail "play stopped early: host at '$(latest "$HOST_SIDE")', joiner at '$(latest "$JOIN_SIDE")'"
fi
compare_talk "during play"
say "        host path: $(path_of "$HOST_SIDE"), joiner path: $(path_of "$JOIN_SIDE")"
SETTLED=$(lines "$HOST_SIDE" | grep '^state ' | tail -1 | sed 's/.*hash=\(-\{0,1\}[0-9]*\).*/\1/')

# Both sides must say "synced" again, with the hash the board had before.
expect_resync() {
    local what=$1 before_host=$2 before_join=$3 ok=1
    local end=$((SECONDS + 90))
    while [ $SECONDS -lt $end ]; do
        [ "$(count "$HOST_SIDE" 'synced ')" -gt "$before_host" ] && [ "$(count "$JOIN_SIDE" 'synced ')" -gt "$before_join" ] && { ok=0; break; }
        sleep 1
    done
    if [ $ok -ne 0 ]; then fail "$what: the two sides did not reconnect within 90 seconds"; return; fi
    local h j; h=$(last_synced "$HOST_SIDE"); j=$(last_synced "$JOIN_SIDE")
    if [ "$h" = "$SETTLED" ] && [ "$j" = "$SETTLED" ]; then
        pass "$what: reconnected, and both sides still hold the same board"
    else
        fail "$what: boards differ after reconnecting (before $SETTLED, host $h, joiner $j)"
    fi
}

# ------------------------------ 3. short and 4. long background, 5. restart

for side in "$HOST_SIDE" "$JOIN_SIDE"; do
    is_dev "$side" || continue
    s=$(serial "$side")

    say "3. A few seconds in the background, on $s"
    bh=$(count "$HOST_SIDE" 'synced '); bj=$(count "$JOIN_SIDE" 'synced ')
    "$ADB" -s "$s" shell input keyevent KEYCODE_HOME
    sleep 4
    start_app "$s"
    sleep 4
    if [ "$(count "$HOST_SIDE" 'synced ')" -eq "$bh" ] && [ "$(count "$JOIN_SIDE" 'synced ')" -eq "$bj" ] &&
        lines "$HOST_SIDE" | grep '^status=' | tail -1 | grep -q Connected &&
        lines "$JOIN_SIDE" | grep '^status=' | tail -1 | grep -q Connected; then
        pass "the connection stayed up"
    else
        fail "the connection dropped during a short stay in the background"
    fi

    say "4. $AWAY seconds in the background, on $s"
    bh=$(count "$HOST_SIDE" 'synced '); bj=$(count "$JOIN_SIDE" 'synced ')
    "$ADB" -s "$s" shell input keyevent KEYCODE_HOME
    sleep "$AWAY"
    start_app "$s"
    expect_resync "after the background" "$bh" "$bj"

    say "5. Kill and restart, on $s"
    bh=$(count "$HOST_SIDE" 'synced '); bj=$(count "$JOIN_SIDE" 'synced ')
    other=$JOIN_SIDE; [ "$side" = "$JOIN_SIDE" ] && other=$HOST_SIDE
    refs "$other" > "$WORK/before.refs"
    "$ADB" -s "$s" shell am force-stop "$PKG"
    # The other side has not noticed yet, and says this to nobody.
    talk_on "$other" say "said-as-you-went"
    talk_on "$other" speak 1500
    sleep 2
    start_app "$s"
    expect_resync "after the restart" "$bh" "$bj"
    expect_recall "$side"
    compare_talk "what was said to a phone that had just gone"
done

# --------------------------------------------------------- 6. keep playing

TARGET=$((SHOTS + MORE))
say "6. $MORE more shots"
talk_on "$JOIN_SIDE" say "shabash"
seed=33
bh=$(count "$HOST_SIDE" 'synced '); bj=$(count "$JOIN_SIDE" 'synced ')
for side in "$HOST_SIDE" "$JOIN_SIDE"; do
    is_dev "$side" && start_app "$(serial "$side")" --es test resume --ei shots "$TARGET" --el seed "$seed"
    seed=$((seed + 11))
done
# That took the game up afresh. A terminal player told to play on at once could
# make two shots before it noticed, and the phone would see only the second.
expect_resync "taken up again" "$bh" "$bj"
for side in "$HOST_SIDE" "$JOIN_SIDE"; do is_dev "$side" || echo "shots $TARGET" >&9; done
if reached "$HOST_SIDE" "$TARGET" 180 && reached "$JOIN_SIDE" "$TARGET" 30; then
    compare_boards "all $TARGET shots"
    compare_talk "by the end"
else
    fail "play stopped early: host at '$(latest "$HOST_SIDE")', joiner at '$(latest "$JOIN_SIDE")'"
fi
say "        host path: $(path_of "$HOST_SIDE"), joiner path: $(path_of "$JOIN_SIDE")"

# ------------------------------------------------- 7. names, 8. a third player

peer_word() { lines "$1" | grep '^peer ' | tail -1 | tr ' ' '\n' | sed -n "s/^$2=//p"; }

say "7. Names"
for side in "$HOST_SIDE" "$JOIN_SIDE"; do
    other=$JOIN_SIDE; [ "$side" = "$JOIN_SIDE" ] && other=$HOST_SIDE
    want=Tester; is_dev "$other" || want=Computer
    got=$(peer_word "$side" name)
    if [ "$got" = "$want" ]; then pass "$(name "$side") knows the other player as $got"; else fail "$(name "$side") has the other player as '$got', not $want"; fi
done

third_lines() { sed -n 's/^CARROM_TEST //p' "$WORK/third.log" 2>/dev/null; }
third_waits() {
    local end=$((SECONDS + $2))
    while [ $SECONDS -lt $end ]; do third_lines | grep -Eq "$1" && return 0; sleep 1; done
    return 1
}

say "8. A third player with the same invite"
"$PEER" join "$TICKET" --shots 0 --stay --name Third > "$WORK/third.log" 2>&1 &
THIRD_PID=$!
if third_waits '^peer .*refused=true' 60; then
    pass "was told the game is full"
else
    fail "was not turned away: $(third_lines | grep -E '^(peer|status|synced)' | tail -3 | tr '\n' ' ')"
fi
kill "$THIRD_PID" 2>/dev/null; THIRD_PID=
if lines "$HOST_SIDE" | grep '^status=' | tail -1 | grep -q Connected && [ "$(peer_word "$HOST_SIDE" name)" != Third ]; then
    pass "the game went on undisturbed"
else
    fail "the third player disturbed the game: $(lines "$HOST_SIDE" | grep -E '^(peer|status)' | tail -2 | tr '\n' ' ')"
fi

# ----------------------------------------- 9. leaving, 10. somebody else joins

say "9. The joiner leaves"
if is_dev "$JOIN_SIDE"; then start_app "$(serial "$JOIN_SIDE")" --es test leave; else echo leave >&9; fi
if wait_for "$HOST_SIDE" '^peer left=true' 30; then
    pass "$(name "$HOST_SIDE") was told"
else
    fail "$(name "$HOST_SIDE") was not told: $(lines "$HOST_SIDE" | grep '^peer ' | tail -1)"
fi

say "10. Somebody else takes the seat"
BEFORE=$(lines "$HOST_SIDE" | grep '^state ' | tail -1 | sed 's/.*hash=\(-\{0,1\}[0-9]*\).*/\1/')
if is_dev "$HOST_SIDE"; then start_app "$(serial "$HOST_SIDE")" --es test free; else echo free >&9; fi
wait_for "$HOST_SIDE" '^peer .*seat=false' 15 || fail "$(name "$HOST_SIDE") did not free the seat"
"$PEER" join "$TICKET" --shots 0 --stay --name Fourth > "$WORK/third.log" 2>&1 &
THIRD_PID=$!
if third_waits '^synced ' 90; then
    took=$(third_lines | grep '^synced ' | tail -1 | sed 's/.*hash=//')
    if [ "$took" = "$BEFORE" ]; then pass "the new player holds the board as it stood"; else fail "the new player holds another board ($took, not $BEFORE)"; fi
    if wait_for "$HOST_SIDE" '^peer .*seat=true name=Fourth' 15; then pass "and has the seat"; else fail "the host did not seat them: $(lines "$HOST_SIDE" | grep '^peer ' | tail -1)"; fi
else
    fail "nobody could take the seat: $(third_lines | grep -E '^(peer|status)' | tail -3 | tr '\n' ' ')"
fi

say
if [ $FAILED -eq 0 ]; then say "PASS"; else say "FAIL"; fi
exit $FAILED
