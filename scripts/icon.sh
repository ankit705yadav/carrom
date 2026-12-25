#!/usr/bin/env bash
# Paints the launcher icon afresh and puts it in place at every size. Needs ImageMagick.
set -euo pipefail
cd "$(dirname "$0")/.."
./gradlew -q :app:testDebugUnitTest --tests '*IconPainter*' --rerun
for d in mdpi:108 hdpi:162 xhdpi:216 xxhdpi:324 xxxhdpi:432; do
    out=app/src/main/res/mipmap-${d%:*}; mkdir -p "$out"
    for n in back front; do magick "app/build/look/icon_$n.png" -filter Lanczos -resize "${d#*:}x" -quality 92 -define webp:alpha-quality=95 "$out/ic_launcher_$n.webp"; done
done
# The same picture for the top of the README.
mkdir -p docs && magick app/build/look/icon_seen.png -filter Lanczos -resize 192x docs/icon.png
