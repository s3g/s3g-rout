#!/bin/zsh
set -euo pipefail

APP_DIR="${0:A:h:h}"
MIN_SDK=23
INCLUDE_FONTS=false
INCLUDE_ROUT_ICON=false
INCLUDE_SHIZUKU=false
VARIANT="${1:-xy}"
case "$VARIANT" in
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
                 "$APP_DIR/src/com/s3g/midixy/RoutSpaceProjection.java"
                 "$APP_DIR/src/com/s3g/midixy/GestureMidiMap.java"
                 "$APP_DIR/src/com/s3g/midixy/GestureScenes.java"
                 "$APP_DIR/src/com/s3g/midixy/RoutSceneLibrary.java"
                 "$APP_DIR/src/com/s3g/midixy/RoutDocuments.java"
                 "$APP_DIR/src/com/s3g/midixy/PanelStyle.java"
                 "$APP_DIR/src/com/s3g/midixy/PopupInk.java"
                 "$APP_DIR/src/com/s3g/midixy/RoutThorPresentation.java"
                 "$APP_DIR/src/com/s3g/midixy/RoutLoopTimeline.java"
                 "$APP_DIR/src/com/s3g/midixy/RoutSlider.java"
                 "$APP_DIR/src/com/s3g/midixy/GestureActivity.java")
        APK_NAME=s3g-rout.apk
        INCLUDE_ROUT_ICON=true
        VERSION_CODE=17
        VERSION_NAME=0.17
        ;;
    thor|thor-release)
        MIN_SDK=26
        INCLUDE_FONTS=true
        INCLUDE_SHIZUKU=true
        BUILD_DIR="$APP_DIR/build-thor"
        MANIFEST="$APP_DIR/GestureManifest-thor.xml"
        SOURCES=("$APP_DIR/src/com/s3g/midixy/GestureEngine.java"
                 "$APP_DIR/src/com/s3g/midixy/GestureAutomation.java"
                 "$APP_DIR/src/com/s3g/midixy/GestureGenerator.java"
                 "$APP_DIR/src/com/s3g/midixy/GestureGroupMotion.java"
                 "$APP_DIR/src/com/s3g/midixy/GestureRingsView.java"
                 "$APP_DIR/src/com/s3g/midixy/GestureSpaceView.java"
                 "$APP_DIR/src/com/s3g/midixy/RoutSpaceProjection.java"
                 "$APP_DIR/src/com/s3g/midixy/GestureMidiMap.java"
                 "$APP_DIR/src/com/s3g/midixy/GestureScenes.java"
                 "$APP_DIR/src/com/s3g/midixy/RoutSceneLibrary.java"
                 "$APP_DIR/src/com/s3g/midixy/RoutDocuments.java"
                 "$APP_DIR/src/com/s3g/midixy/PanelStyle.java"
                 "$APP_DIR/src/com/s3g/midixy/PopupInk.java"
                 "$APP_DIR/src/com/s3g/midixy/RoutThorPresentation.java"
                 "$APP_DIR/src/com/s3g/midixy/RoutLoopTimeline.java"
                 "$APP_DIR/src/com/s3g/midixy/RoutSlider.java"
                 "$APP_DIR/src/com/s3g/midixy/GestureActivity.java")
        APK_NAME=s3g-rout-thor.apk
        INCLUDE_ROUT_ICON=true
        VERSION_CODE=78
        VERSION_NAME=0.49
        if [[ "$VARIANT" == thor ]]; then
            VERSION_CODE=77
            VERSION_NAME=0.49-test.68
        fi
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
        print -u2 "Usage: $0 [xy|gesture|thor|thor-release|nout]"
        exit 1
        ;;
esac

if $INCLUDE_ROUT_ICON; then
    SOURCES+=("$APP_DIR/src/com/s3g/midixy/RoutMidiNotes.java"
              "$APP_DIR/src/com/s3g/midixy/RoutModulation.java" "$APP_DIR/src/com/s3g/midixy/RoutBankGroups.java"
              "$APP_DIR/src/com/s3g/midixy/RoutModulationMixer.java"
              "$APP_DIR/src/com/s3g/midixy/RoutModEditor.java"
              "$APP_DIR/src/com/s3g/midixy/RoutModPatchView.java"
              "$APP_DIR/src/com/s3g/midixy/RoutMidiInput.java"
              "$APP_DIR/src/com/s3g/midixy/RoutDj44.java"
              "$APP_DIR/src/com/s3g/midixy/LowformPatch.java"
              "$APP_DIR/src/com/s3g/midixy/MembraneKickPatch.java"
              "$APP_DIR/src/com/s3g/midixy/MediumMaterial.java"
              "$APP_DIR/src/com/s3g/midixy/MediumPatch.java"
              "$APP_DIR/src/com/s3g/midixy/RoutMedium.java"
              "$APP_DIR/src/com/s3g/midixy/ScannedPatch.java"
              "$APP_DIR/src/com/s3g/midixy/RoutSynthPresets.java"
              "$APP_DIR/src/com/s3g/midixy/RoutSynth.java"
              "$APP_DIR/src/com/s3g/midixy/RoutSynthBankFx.java"
              "$APP_DIR/src/com/s3g/midixy/RoutSynthVoices.java" \
              "$APP_DIR/src/com/s3g/midixy/RoutSynthField.java"
              "$APP_DIR/src/com/s3g/midixy/RoutSynthGeometry.java"
              "$APP_DIR/src/com/s3g/midixy/RoutVoronoi.java"
              "$APP_DIR/src/com/s3g/midixy/RoutPercussion.java"
              "$APP_DIR/src/com/s3g/midixy/RoutSliceSample.java"
              "$APP_DIR/src/com/s3g/midixy/RoutWavCues.java"
              "$APP_DIR/src/com/s3g/midixy/RoutSliceEditor.java"
              "$APP_DIR/src/com/s3g/midixy/RoutSampler.java"
              "$APP_DIR/src/com/s3g/midixy/RoutSliceVoice.java"
              "$APP_DIR/src/com/s3g/midixy/RoutParameterClips.java"
              "$APP_DIR/src/com/s3g/midixy/RoutClipTimeline.java"
              "$APP_DIR/src/com/s3g/midixy/RoutPercussionAudio.java"
              "$APP_DIR/src/com/s3g/midixy/RoutPercussionField.java"
              "$APP_DIR/src/com/s3g/midixy/RoutPercussionMix.java"
              "$APP_DIR/src/com/s3g/midixy/RoutWaveCapture.java"
              "$APP_DIR/src/com/s3g/midixy/RoutReverb.java"
              "$APP_DIR/src/com/s3g/midixy/RoutDrumBus.java"
              "$APP_DIR/src/com/s3g/midixy/RoutMixerControl.java"
              "$APP_DIR/src/com/s3g/midixy/BoxTouch.java"
              "$APP_DIR/src/com/s3g/midixy/RoutMixerNavigation.java"
              "$APP_DIR/src/com/s3g/midixy/RoutMixerEq.java"
              "$APP_DIR/src/com/s3g/midixy/RoutHistory.java"
              "$APP_DIR/src/com/s3g/midixy/RoutClipboard.java"
              "$APP_DIR/src/com/s3g/midixy/RoutDialog.java"
              "$APP_DIR/src/com/s3g/midixy/RoutDrumSynth.java"
              "$APP_DIR/src/com/s3g/midixy/RoutOutputBuffer.java"
              "$APP_DIR/src/com/s3g/midixy/ThorOutputLayout.java"
              "$APP_DIR/src/com/s3g/midixy/RoutOutputTrim.java"
              "$APP_DIR/src/com/s3g/midixy/RoutHighPass.java"
              "$APP_DIR/src/com/s3g/midixy/RoutHighPassPlot.java"
              "$APP_DIR/src/com/s3g/midixy/RoutNativeDrums.java"
              "$APP_DIR/src/com/s3g/midixy/TonePages.java"
              "$APP_DIR/src/com/s3g/midixy/FullFmPatch.java"
              "$APP_DIR/src/com/s3g/midixy/FullResonPatch.java"
              "$APP_DIR/src/com/s3g/midixy/FullTablePatch.java"
              "$APP_DIR/src/com/s3g/midixy/FullNoisePatch.java"
              "$APP_DIR/src/com/s3g/midixy/RoutDrumPatch.java"
              "$APP_DIR/src/com/s3g/midixy/RoutDrumPresets.java"
              "$APP_DIR/src/com/s3g/midixy/RoutDrumFactory.java"
              "$APP_DIR/src/com/s3g/midixy/RoutSoundBrowser.java"
              "$APP_DIR/src/com/s3g/midixy/RoutDrumEditor.java"
              "$APP_DIR/src/com/s3g/midixy/RoutParameterField.java"
              "$APP_DIR/src/com/s3g/midixy/RoutFxEditor.java"
              "$APP_DIR/src/com/s3g/midixy/RoutPercussionGeometry.java"
              "$APP_DIR/src/com/s3g/midixy/RoutSceneChain.java"
              "$APP_DIR/src/com/s3g/midixy/RoutCaptureControls.java"
              "$APP_DIR/src/com/s3g/midixy/RoutController.java"
              "$APP_DIR/src/com/s3g/midixy/RoutScreenVideo.java"
              "$APP_DIR/src/com/s3g/midixy/RoutTransferLibrary.java"
              "$APP_DIR/src/com/s3g/midixy/RoutVideo.java"
              "$APP_DIR/src/com/s3g/midixy/RoutWebShare.java" "$APP_DIR"/src/com/s3g/finder/*.java)
fi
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
    APK_NAME="s3g-rout-thor-v$VERSION_NAME.apk"
fi

mkdir -p "$BUILD_DIR"
STAGING="$(mktemp -d "$BUILD_DIR/staging.XXXXXXXX")"
trap 'rm -r -- "$STAGING"' EXIT
mkdir -p "$STAGING/classes" "$STAGING/dex" "$STAGING/assets/licenses"
cp "$APP_DIR/LICENSE" "$STAGING/assets/licenses/ROUT-BSD-3-Clause.txt"
if $INCLUDE_ROUT_ICON; then
    cp "$APP_DIR/assets/licenses/Thru-Reverb-LICENSE.txt" "$STAGING/assets/licenses/"
fi
if $INCLUDE_FONTS; then
    cp -R "$APP_DIR/assets/fonts" "$APP_DIR/assets/share" "$STAGING/assets/"
fi

if $INCLUDE_SHIZUKU; then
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
fi

compile_path="$ANDROID_JAR"
libraries=()
if $INCLUDE_SHIZUKU; then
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
    SOURCES+=("$STAGING/generated/com/s3g/midixy/IRoutUsbMidi.java"
              "$APP_DIR/src/thor/com/s3g/midixy/ShizukuUsbMidi.java"
              "$APP_DIR/src/thor/com/s3g/midixy/RoutUsbMidiService.java")
    cp "$APP_DIR/assets/licenses/Shizuku-API-LICENSE.txt" "$STAGING/assets/licenses/"
elif $INCLUDE_ROUT_ICON; then
    SOURCES+=("$APP_DIR/src/gesture/com/s3g/midixy/ShizukuUsbMidi.java")
fi
if $INCLUDE_ROUT_ICON; then
    SOURCES+=("$APP_DIR/src/com/s3g/midixy/RoutUsbMidi.java")
fi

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

link_resources=()
if $INCLUDE_ROUT_ICON; then
    "$BUILD_TOOLS/aapt2" compile --dir "$APP_DIR/res" -o "$STAGING/resources.zip"
    link_resources=("$STAGING/resources.zip")
fi
"$BUILD_TOOLS/aapt2" link \
    "${link_resources[@]}" \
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
if $INCLUDE_SHIZUKU; then
    (cd "$STAGING" && zip -q with-dex.apk lib/arm64-v8a/librout_drums.so)
fi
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
