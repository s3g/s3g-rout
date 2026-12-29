#!/usr/bin/env bash
# Run with bash tests/android/insert-menu.sh on a connected Thor. ANDROID_SERIAL selects a device.
set -euo pipefail
root=$(cd "$(dirname "$0")/../.." && pwd)
package=com.s3g.rout.insertcheck
adb get-state >/dev/null
if adb shell pm path "$package" | grep -q '^package:'; then
    echo "The insert-check package is already installed." >&2
    exit 1
fi
stage=$(mktemp -d)
installed=false
cleanup() {
    if [[ $installed == true ]]; then adb uninstall "$package" >/dev/null; fi
    rm -rf -- "$stage"
}
trap cleanup EXIT
cp -R "$root/src" "$root/scripts" "$stage/"
for resource in res assets native LICENSE; do ln -s "$root/$resource" "$stage/$resource"; done
cp "$root/AndroidManifest.xml" "$stage/"
cp "$root/tests/android/InsertMenuCheck.java" "$stage/src/com/s3g/midixy/"
# Give the test its own files, preferences and Shizuku authority, with the same Thor UI.
python3 - "$stage" "$package" <<'PY'
from pathlib import Path
import sys
stage, package = Path(sys.argv[1]), sys.argv[2]
manifest = stage / "AndroidManifest.xml"
xml = manifest.read_text().replace("com.s3g.rout.thor", package)
xml = xml.replace('android:label="s3g ROUT"', 'android:label="ROUT Insert Check"')
manifest.write_text(xml.replace("</manifest>",
    f'    <instrumentation android:name="com.s3g.midixy.InsertMenuCheck" android:targetPackage="{package}" />\n</manifest>'))
activity = stage / "src/com/s3g/midixy/GestureActivity.java"
source = activity.read_text()
match = '"com.s3g.rout.thor".equals(getPackageName())'
assert source.count(match) == 1, "Check the Thor build selector before running this test"
activity.write_text(source.replace(match, f'"{package}".equals(getPackageName())'))
PY
ROUT_SHIZUKU_CACHE="${ROUT_SHIZUKU_CACHE:-$root/build/shizuku}" "$stage/scripts/build.sh" thor
adb install "$stage/build-thor/s3g-rout-thor.apk"
installed=true
result=$(adb shell am instrument -w "$package/com.s3g.midixy.InsertMenuCheck")
echo "$result"
grep -q 'INSTRUMENTATION_RESULT: result=PASS:' <<< "$result"
