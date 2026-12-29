#!/bin/zsh
set -euo pipefail

APP_DIR="${0:A:h:h}"
MIN_SDK=26
BUILD_DIR="$APP_DIR/build-thor"
MANIFEST="$APP_DIR/AndroidManifest.xml"
VARIANT="${1:-thor}"
if (( $# > 1 )); then print -u2 "Usage: $0 [thor|thor-release]"; exit 2; fi
case "$VARIANT" in
    thor)
        APK_NAME=s3g-rout-thor.apk
        VERSION_CODE=104
        VERSION_NAME=0.50-test.26
        ;;
    thor-release)
        VERSION_CODE=105
        VERSION_NAME=0.50
        APK_NAME="s3g-rout-thor-v$VERSION_NAME.apk"
        ;;
    *) print -u2 "Usage: $0 [thor|thor-release]"; exit 2 ;;
esac
SOURCES=("$APP_DIR"/src/com/s3g/midixy/*.java "$APP_DIR"/src/com/s3g/finder/*.java
         "$APP_DIR"/src/thor/com/s3g/midixy/*.java)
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

if [[ "$VARIANT" == thor-release ]]; then
    KEYSTORE="${ROUT_RELEASE_KEYSTORE:?Set ROUT_RELEASE_KEYSTORE to the ROUT release keystore.}"
    : "${ROUT_RELEASE_KEY_PASSWORD:?Set ROUT_RELEASE_KEY_PASSWORD from your password store.}"
    if [[ ! -f "$KEYSTORE" ]]; then
        print -u2 "Release keystore not found: $KEYSTORE"
        exit 1
    fi
fi

mkdir -p "$BUILD_DIR"
STAGING="$(mktemp -d "$BUILD_DIR/staging.XXXXXXXX")"
trap 'rm -r -- "$STAGING"' EXIT
mkdir -p "$STAGING/classes" "$STAGING/dex" "$STAGING/assets/licenses"
cp "$APP_DIR/LICENSE" "$STAGING/assets/licenses/ROUT-BSD-3-Clause.txt"
cp "$APP_DIR/assets/licenses/Thru-Reverb-LICENSE.txt" "$STAGING/assets/licenses/"
cp -R "$APP_DIR/assets/fonts" "$APP_DIR/assets/share" "$STAGING/assets/"

rout_ndk="${ROUT_NDK_ROOT:-$SDK_ROOT/ndk/${ROUT_NDK_VERSION:-30.0.16248370}}"
ndk_compilers=("$rout_ndk"/toolchains/llvm/prebuilt/*/bin/aarch64-linux-android26-clang++(N))
if (( ${#ndk_compilers} != 1 )); then
    print -u2 "Install the Android NDK or set ROUT_NDK_ROOT to the selected NDK."
    exit 1
fi
mkdir -p "$STAGING/lib/arm64-v8a"
"${ndk_compilers[1]}" -std=c++17 -O3 -shared -static-libstdc++ -fvisibility=hidden \
    -Wl,-z,max-page-size=16384 -o "$STAGING/lib/arm64-v8a/librout_drums.so" \
    "$APP_DIR/native/RoutNativeDrums.cpp"
"${ndk_compilers[1]:h}/llvm-strip" --strip-unneeded "$STAGING/lib/arm64-v8a/librout_drums.so"
if [[ -f "$rout_ndk/NOTICE.toolchain" ]]; then
    cp "$rout_ndk/NOTICE.toolchain" "$STAGING/assets/licenses/Android-NDK-NOTICE.toolchain.txt"
fi

compile_path="$ANDROID_JAR"
libraries=()
shizuku_cache="${ROUT_SHIZUKU_CACHE:-$APP_DIR/build/shizuku}"
bash "$APP_DIR/scripts/shizuku-deps.sh" "$shizuku_cache"
for artifact in api provider shared aidl; do
    library="$STAGING/shizuku-$artifact.jar"
    unzip -p "$shizuku_cache/$artifact-13.1.5.aar" classes.jar > "$library"
    libraries+=("$library")
    compile_path="$compile_path:$library"
done
compile_path="$compile_path:$shizuku_cache/annotation-1.3.0.jar"
mkdir -p "$STAGING/generated"
"$BUILD_TOOLS/aidl" -o"$STAGING/generated" "$APP_DIR/src/aidl/com/s3g/midixy/IRoutUsbMidi.aidl"
SOURCES+=("$STAGING/generated/com/s3g/midixy/IRoutUsbMidi.java")
cp "$APP_DIR/assets/licenses/Shizuku-API-LICENSE.txt" "$STAGING/assets/licenses/"

javac \
    --release 8 \
    -encoding UTF-8 \
    -classpath "$compile_path" \
    -d "$STAGING/classes" \
    "${SOURCES[@]}"

jar cf "$STAGING/classes.jar" -C "$STAGING/classes" .
"$BUILD_TOOLS/d8" \
    --min-api "$MIN_SDK" \
    --lib "$ANDROID_JAR" \
    --output "$STAGING/dex" \
    "$STAGING/classes.jar" "${libraries[@]}"

"$BUILD_TOOLS/aapt2" compile --dir "$APP_DIR/res" -o "$STAGING/resources.zip"
"$BUILD_TOOLS/aapt2" link \
    "$STAGING/resources.zip" \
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
(cd "$STAGING" && zip -q with-dex.apk lib/arm64-v8a/librout_drums.so)
"$BUILD_TOOLS/zipalign" -f -p 4 \
    "$STAGING/with-dex.apk" "$STAGING/aligned.apk"

if [[ "$VARIANT" == thor-release ]]; then
    signing=(--ks "$KEYSTORE" --ks-key-alias "${ROUT_RELEASE_KEY_ALIAS:-rout-release}"
             --ks-pass env:ROUT_RELEASE_KEY_PASSWORD --key-pass env:ROUT_RELEASE_KEY_PASSWORD)
else
    KEYSTORE="${ROUT_DEBUG_KEYSTORE:-$APP_DIR/.debug/debug.keystore}"
    if [[ ! -f "$KEYSTORE" ]]; then
        if [[ -n "${ROUT_DEBUG_KEYSTORE:-}" ]]; then print -u2 "Configured debug keystore not found"; exit 1; fi
        mkdir -p "$APP_DIR/.debug"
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
    signing=(--ks "$KEYSTORE" --ks-pass pass:android --key-pass pass:android)
fi

"$BUILD_TOOLS/apksigner" sign "${signing[@]}" \
    --out "$STAGING/$APK_NAME" "$STAGING/aligned.apk"

"$BUILD_TOOLS/apksigner" verify --verbose "$STAGING/$APK_NAME"
if [[ "$VARIANT" == thor-release ]]; then
    # Signing identity of the distributed ROUT 0.48 APK.
    certificate=$("$BUILD_TOOLS/apksigner" verify --print-certs "$STAGING/$APK_NAME")
    if ! grep -Fxq 'Signer #1 certificate SHA-256 digest: 999262dab9767394cbea5f489edbc711e1d4018ec7a45238732e95b099384adb' <<< "$certificate"; then
        print -u2 "Signing certificate does not match the published ROUT Thor APK."
        exit 1
    fi
fi
"$BUILD_TOOLS/zipalign" -c -p 4 "$STAGING/$APK_NAME"
mv "$STAGING/$APK_NAME" "$BUILD_DIR/$APK_NAME"
print "Built $BUILD_DIR/$APK_NAME"
