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
#
# PEER_FLAGS is handed to the player on this computer. `PEER_FLAGS=--realtime`
# makes it behave like a phone: it aims for a second before each shot and lets
# shots roll at their real speed.
#
# Devices are listed by `adb devices`. The debug build is installed on them
# and its saved game is cleared. Set SKIP_BUILD=1 to use what is already built.

set -uo pipefail

ROOT=$(cd "$(dirname "$0")/.." && pwd)
ADB=${ADB:-$(command -v adb || echo "$HOME/Android/Sdk/platform-tools/adb")}
APK="$ROOT/app/build/outputs/apk/debug/app-debug.apk"
PEER="$ROOT/peer/build/install/peer/bin/peer"
PKG=app.carrom.p2p
SHOTS=${SHOTS:-10}
MORE=${MORE:-4}
AWAY=${AWAY:-22}
WORK=$(mktemp -d)
FAILED=0

say()  { printf '%s\n' "$*"; }
pass() { say "  ok    $*"; }
fail() { say "  FAIL  $*"; FAILED=1; }
die()  { say "error: $*"; cleanup; exit 2; }

cleanup() {
    [ -n "${PEER_PID:-}" ] && kill "$PEER_PID" 2>/dev/null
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

# ------------------------------------------------------------------- set up

if [ -z "${SKIP_BUILD:-}" ]; then
    say "Building"
    (cd "$ROOT" && ./gradlew -q :app:assembleDebug :peer:installDist) || die "build failed"
fi
[ -f "$APK" ] || die "no debug app at $APK"
[ -x "$PEER" ] || die "no command-line player at $PEER"

for side in "$HOST_SIDE" "$JOIN_SIDE"; do
    is_dev "$side" || continue
    s=$(serial "$side")
    "$ADB" -s "$s" get-state >/dev/null 2>&1 || die "device $s is not attached"
    "$ADB" -s "$s" install -r "$APK" >/dev/null || die "could not install on $s"
    "$ADB" -s "$s" shell pm clear "$PKG" >/dev/null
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
    "$PEER" host --shots "$SHOTS" --seed 11 --stay ${PEER_FLAGS:-} < "$WORK/peer.in" > "$WORK/peer.log" 2>&1 &
    PEER_PID=$!
fi
wait_for "$HOST_SIDE" '^ticket=' 60 || die "$(name "$HOST_SIDE") never produced an invite (is it online?)"
TICKET=$(lines "$HOST_SIDE" | sed -n 's/^ticket=//p' | tail -1)
pass "$(name "$HOST_SIDE") made an invite (${#TICKET} characters)"

if is_dev "$JOIN_SIDE"; then
    start_app "$(serial "$JOIN_SIDE")" --es test join --es ticket "$TICKET" --ei shots "$SHOTS" --el seed 22
else
    "$PEER" join "$TICKET" --shots "$SHOTS" --seed 22 --stay ${PEER_FLAGS:-} < "$WORK/peer.in" > "$WORK/peer.log" 2>&1 &
    PEER_PID=$!
fi
if wait_for "$JOIN_SIDE" '^synced ' 90 && wait_for "$HOST_SIDE" '^synced ' 30; then
    pass "$(name "$JOIN_SIDE") joined"
else
    die "the two sides never connected"
fi

# ------------------------------------------------------------- 2. ten shots

say "2. $SHOTS shots"
if reached "$HOST_SIDE" "$SHOTS" 180 && reached "$JOIN_SIDE" "$SHOTS" 30; then
    compare_boards "first $SHOTS shots"
else
    fail "play stopped early: host at '$(latest "$HOST_SIDE")', joiner at '$(latest "$JOIN_SIDE")'"
fi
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
    "$ADB" -s "$s" shell am force-stop "$PKG"
    sleep 2
    start_app "$s"
    expect_resync "after the restart" "$bh" "$bj"
done

# --------------------------------------------------------- 6. keep playing

TARGET=$((SHOTS + MORE))
say "6. $MORE more shots"
seed=33
for side in "$HOST_SIDE" "$JOIN_SIDE"; do
    if is_dev "$side"; then
        start_app "$(serial "$side")" --es test resume --ei shots "$TARGET" --el seed "$seed"
    else
        echo "shots $TARGET" >&9
    fi
    seed=$((seed + 11))
done
if reached "$HOST_SIDE" "$TARGET" 180 && reached "$JOIN_SIDE" "$TARGET" 30; then
    compare_boards "all $TARGET shots"
else
    fail "play stopped early: host at '$(latest "$HOST_SIDE")', joiner at '$(latest "$JOIN_SIDE")'"
fi
say "        host path: $(path_of "$HOST_SIDE"), joiner path: $(path_of "$JOIN_SIDE")"

say
if [ $FAILED -eq 0 ]; then say "PASS"; else say "FAIL"; fi
exit $FAILED
