#!/bin/zsh
set -euo pipefail

APP_DIR="${0:A:h:h}"
MIN_SDK=23
INCLUDE_FONTS=false
case "${1:-xy}" in
    xy)
        BUILD_DIR="$APP_DIR/build"
        MANIFEST="$APP_DIR/AndroidManifest.xml"
        SOURCES=("$APP_DIR/src/com/s3g/midixy/MainActivity.java")
        APK_NAME=s3g-midi-xy.apk
        VERSION_CODE=2
        VERSION_NAME=1.1
        ;;
    gesture)
        BUILD_DIR="$APP_DIR/build-gesture"
        MANIFEST="$APP_DIR/GestureManifest.xml"
        SOURCES=("$APP_DIR/src/com/s3g/midixy/GestureEngine.java"
                 "$APP_DIR/src/com/s3g/midixy/GestureAutomation.java"
                 "$APP_DIR/src/com/s3g/midixy/GestureGenerator.java"
                 "$APP_DIR/src/com/s3g/midixy/GestureGroupMotion.java"
                 "$APP_DIR/src/com/s3g/midixy/GestureRingsView.java"
                 "$APP_DIR/src/com/s3g/midixy/GestureSpaceView.java"
                 "$APP_DIR/src/com/s3g/midixy/GestureMidiMap.java"
                 "$APP_DIR/src/com/s3g/midixy/GestureScenes.java"
                 "$APP_DIR/src/com/s3g/midixy/RoutSceneLibrary.java"
                 "$APP_DIR/src/com/s3g/midixy/RoutDocuments.java"
                 "$APP_DIR/src/com/s3g/midixy/PanelStyle.java"
                 "$APP_DIR/src/com/s3g/midixy/RoutThorPresentation.java"
                 "$APP_DIR/src/com/s3g/midixy/RoutLoopTimeline.java"
                 "$APP_DIR/src/com/s3g/midixy/RoutSlider.java"
                 "$APP_DIR/src/com/s3g/midixy/GestureActivity.java")
        APK_NAME=s3g-rout.apk
        VERSION_CODE=14
        VERSION_NAME=0.14
        ;;
    thor)
        MIN_SDK=26
        INCLUDE_FONTS=true
        BUILD_DIR="$APP_DIR/build-thor"
        MANIFEST="$APP_DIR/GestureManifest-thor.xml"
        SOURCES=("$APP_DIR/src/com/s3g/midixy/GestureEngine.java"
                 "$APP_DIR/src/com/s3g/midixy/GestureAutomation.java"
                 "$APP_DIR/src/com/s3g/midixy/GestureGenerator.java"
                 "$APP_DIR/src/com/s3g/midixy/GestureGroupMotion.java"
                 "$APP_DIR/src/com/s3g/midixy/GestureRingsView.java"
                 "$APP_DIR/src/com/s3g/midixy/GestureSpaceView.java"
                 "$APP_DIR/src/com/s3g/midixy/GestureMidiMap.java"
                 "$APP_DIR/src/com/s3g/midixy/GestureScenes.java"
                 "$APP_DIR/src/com/s3g/midixy/RoutSceneLibrary.java"
                 "$APP_DIR/src/com/s3g/midixy/RoutDocuments.java"
                 "$APP_DIR/src/com/s3g/midixy/PanelStyle.java"
                 "$APP_DIR/src/com/s3g/midixy/RoutThorPresentation.java"
                 "$APP_DIR/src/com/s3g/midixy/RoutLoopTimeline.java"
                 "$APP_DIR/src/com/s3g/midixy/RoutSlider.java"
                 "$APP_DIR/src/com/s3g/midixy/GestureActivity.java")
        APK_NAME=s3g-rout-thor.apk
        VERSION_CODE=14
        VERSION_NAME=0.14
        ;;
    nout)
        NOUT_REPO="${NOUT_REPO_DIR:-$APP_DIR/../s3g-nout}"
        if [[ ! -x "$NOUT_REPO/scripts/build.sh" ]]; then
            print -u2 "Build NOUT from s3g-nout or set NOUT_REPO_DIR to its checkout."
            exit 1
        fi
        exec "$NOUT_REPO/scripts/build.sh"
        ;;
    *)
        print -u2 "Usage: $0 [xy|gesture|thor|nout]"
        exit 1
        ;;
esac
source "$APP_DIR/scripts/jdk.sh"
if [[ "$OSTYPE" == darwin* ]]; then
    default_sdk="$HOME/Library/Android/sdk"
else
    default_sdk="$HOME/Android/Sdk"
fi
SDK_ROOT="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-$default_sdk}}"
BUILD_TOOLS="$SDK_ROOT/build-tools/34.0.0"
ANDROID_JAR="$SDK_ROOT/platforms/android-34/android.jar"

if [[ ! -f "$ANDROID_JAR" ]]; then
    print -u2 "Android SDK validation failed: $ANDROID_JAR"
    exit 1
fi

mkdir -p "$BUILD_DIR" "$APP_DIR/.debug"
STAGING="$(mktemp -d "$BUILD_DIR/staging.XXXXXXXX")"
trap 'rm -r -- "$STAGING"' EXIT
mkdir -p "$STAGING/classes" "$STAGING/dex" "$STAGING/assets/licenses"
cp "$APP_DIR/LICENSE" "$STAGING/assets/licenses/ROUT-BSD-3-Clause.txt"
if $INCLUDE_FONTS; then
    cp -R "$APP_DIR/assets/fonts" "$STAGING/assets/"
fi

javac \
    --release 8 \
    -encoding UTF-8 \
    -classpath "$ANDROID_JAR" \
    -d "$STAGING/classes" \
    "${SOURCES[@]}"

jar cf "$STAGING/classes.jar" -C "$STAGING/classes" .
"$BUILD_TOOLS/d8" \
    --min-api "$MIN_SDK" \
    --lib "$ANDROID_JAR" \
    --output "$STAGING/dex" \
    "$STAGING/classes.jar"

"$BUILD_TOOLS/aapt2" link \
    --manifest "$MANIFEST" \
    -A "$STAGING/assets" \
    -I "$ANDROID_JAR" \
    --min-sdk-version "$MIN_SDK" \
    --target-sdk-version 34 \
    --version-code "$VERSION_CODE" \
    --version-name "$VERSION_NAME" \
    -o "$STAGING/base.apk"

cp "$STAGING/base.apk" "$STAGING/with-dex.apk"
zip -q -j "$STAGING/with-dex.apk" "$STAGING/dex/classes.dex"
"$BUILD_TOOLS/zipalign" -f -p 4 \
    "$STAGING/with-dex.apk" "$STAGING/aligned.apk"

KEYSTORE="$APP_DIR/.debug/debug.keystore"
if [[ ! -f "$KEYSTORE" ]]; then
    keytool -genkeypair -v \
        -keystore "$KEYSTORE" \
        -storepass android \
        -alias androiddebugkey \
        -keypass android \
        -dname "CN=Android Debug,O=s3g,C=US" \
        -keyalg RSA \
        -keysize 2048 \
        -validity 10000
fi

"$BUILD_TOOLS/apksigner" sign \
    --ks "$KEYSTORE" \
    --ks-pass pass:android \
    --key-pass pass:android \
    --out "$STAGING/$APK_NAME" \
    "$STAGING/aligned.apk"

"$BUILD_TOOLS/apksigner" verify --verbose "$STAGING/$APK_NAME"
mv "$STAGING/$APK_NAME" "$BUILD_DIR/$APK_NAME"
print "Built $BUILD_DIR/$APK_NAME"
