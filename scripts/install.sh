#!/bin/zsh
set -euo pipefail

APP_DIR="${0:A:h:h}"
APK="$APP_DIR/build/s3g-midi-xy.apk"

if [[ ! -f "$APK" ]]; then
    print -u2 "Build the app first: $APP_DIR/scripts/build.sh"
    exit 1
fi

adb install --no-streaming -r "$APK"
adb shell am start -n com.s3g.midixy/.MainActivity
