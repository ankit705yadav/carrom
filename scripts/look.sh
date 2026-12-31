#!/usr/bin/env bash
#
# Photographs the app in every state worth looking at and puts the pictures
# side by side on one sheet.
#
#   scripts/look.sh OUT_DIR                  every state, on the attached device
#   scripts/look.sh OUT_DIR mid aim won      only these
#
# A name may ask for other conditions: mid@small is a 360 x 640 dp screen,
# mid@text130 and mid@text200 are larger text, mid@tablet a tablet on its side.
# The names themselves are in app/src/debug/kotlin/app/carrom/p2p/Showcase.kt.
#
# Needs ImageMagick. SERIAL picks a device, BUILD=shrunk uses the code as a
# release has it, SKIP_BUILD=1 uses what is already built, KEEP=1 leaves the
# app installed. Whatever is changed on the device is put back, and the app
# that was in front comes back to it.

set -uo pipefail
ROOT=$(cd "$(dirname "$0")/.." && pwd)
ADB_BIN=${ADB:-$(command -v adb || echo "$HOME/Android/Sdk/platform-tools/adb")}
PKG=app.carrom.p2p
BUILD=${BUILD:-debug}
OUT=${1:?where to put the pictures}; shift
STATES=("$@")
[ $# -gt 0 ] || STATES=(home name join howto learn1 learn2 learn3 learn4 settings reaction line update updating updatefail lobby code lobbyother joining full ended differ
    break mid aim soft roll carry foul queen theirs away left free won lost again ask pass passfar names
    words faces note chat chatempty chatover chatface recalled teach teachlines sound record older
    words@small chat@small chat@text200 words@text200 chat@tablet
    teach@small teachlines@small teachlines@text200 teachlines@tablet sound@text200
    mid@small pass@small home@small lobby@small mid@text130 names@text200 home@text200 settings@text200 mid@tablet pass@tablet home@tablet)
SERIAL=${SERIAL:-$(timeout 10 "$ADB_BIN" devices | awk 'NR>1 && $2=="device" {print $1}' | head -1)}
[ -n "$SERIAL" ] || { echo "no device attached"; exit 2; }
adb() { timeout 40 "$ADB_BIN" -s "$SERIAL" "$@"; }
mkdir -p "$OUT"

[ -n "${SKIP_BUILD:-}" ] || (cd "$ROOT" && ./gradlew -q ":app:assemble${BUILD^}") || exit 2
FRONT=$(adb shell dumpsys activity activities | grep -m1 topResumedActivity | sed 's/.* u0 \([^ ]*\) .*/\1/')
SCALE=$(adb shell settings get system font_scale | tr -d '\r')
plain() { adb shell "wm size reset; wm density reset; settings put system font_scale ${SCALE/null/1.0}"; NOW=; }
back() {
    plain
    [ -n "${KEEP:-}" ] || adb uninstall $PKG >/dev/null
    case $FRONT in ""|$PKG/*) ;; *) adb shell am start -n "$FRONT" >/dev/null 2>&1 ;; esac
}
trap back EXIT
adb install -r "$ROOT/app/build/outputs/apk/$BUILD/app-$BUILD.apk" >/dev/null 2>&1 || {
    adb uninstall $PKG >/dev/null; adb install "$ROOT/app/build/outputs/apk/$BUILD/app-$BUILD.apk" >/dev/null || exit 2
}
# So that a recording can be looked at without the question that comes before the first one.
adb shell pm grant $PKG android.permission.RECORD_AUDIO
adb logcat -c
NOW= FRESH=1

for s in "${STATES[@]}"; do
    state=${s%@*}; want=; [ "$state" = "$s" ] || want=${s#*@}
    if [ "$want" != "$NOW" ]; then
        plain
        case $want in
            small) adb shell "wm size 720x1280; wm density 320" ;;
            tablet) adb shell "wm size 2000x1250; wm density 240" ;;
            text*) adb shell "settings put system font_scale $(awk "BEGIN{print ${want#text}/100}")" ;;
        esac
        NOW=$want; FRESH=1; sleep 1
    fi
    # Dialogs outlive the state they were opened in, so those start clean too.
    case $state in home|name) FRESH=1 ;; esac
    [ -z "$FRESH" ] || adb shell am force-stop $PKG
    # Some are a tap away from another state: which one, and what is tapped there.
    from=$state; tap=
    case $state in
        ask) from=mid tap=Leave ;;
        sound) from=mid tap="Sound, on" ;;
        code) from=lobby tap="Show code" ;;
        line) from=settings tap="Kya shot tha!" ;;
        reaction) from=settings tap="Change &#128591;" ;;
    esac
    [ -z "$tap" ] || { FRESH=1; adb shell am force-stop $PKG; }
    adb shell am start -n $PKG/.MainActivity --es show "$from" >/dev/null 2>&1
    [ -z "$FRESH" ] || sleep 1.8
    FRESH=; case $state in name|ask|sound|code|line|reaction) FRESH=1 ;; esac
    [ "$from" = "$state" ] || [ "$from" != settings ] || adb shell 'set -- $(wm size | tail -1 | grep -o "[0-9]*"); input swipe $(($1/2)) $(($2*3/4)) $(($1/2)) $(($2/4)) 600'
    [ -z "$tap" ] || { sleep 1.5; adb shell "uiautomator dump /sdcard/look.xml >/dev/null; cat /sdcard/look.xml; rm /sdcard/look.xml" | tr '>' '\n' |
            grep -F "=\"$tap\"" | grep -o 'bounds="[^"]*"' | tail -1 | grep -o '[0-9]*' | paste -sd' ' |
            awk '{print int(($1+$3)/2), int(($2+$4)/2)}' | { read -r x y && adb shell input tap "$x" "$y"; }; }
    # A lesson is looked at when it has finished playing.
    case $state in learn*) sleep 7 ;; esac
    # What is said stands over a tray for a moment only.
    case $state in words|faces|note|older) sleep "${SOON:-1.7}" ;; *) sleep "${WAIT:-3}" ;; esac
    adb exec-out screencap -p > "$OUT/$s.png"
done
[ "$(adb logcat -d -s AndroidRuntime:E | grep -c "$PKG")" = 0 ] || echo "the app crashed: see adb logcat -s AndroidRuntime"
magick montage -label '%t' $(for s in "${STATES[@]}"; do printf '%s ' "$OUT/$s.png"; done) -tile 8x -geometry 360x800+8+8 -background '#808080' -pointsize 22 "$OUT/sheet.png"
echo "$OUT/sheet.png"
