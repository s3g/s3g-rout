#!/usr/bin/env bash
set -euo pipefail

APP_DIR=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.." && pwd)
BUILD_DIR="$APP_DIR/build-test"
mkdir -p "$BUILD_DIR"

source "$APP_DIR/scripts/jdk.sh"

javac --release 8 -encoding UTF-8 -d "$BUILD_DIR" \
    "$APP_DIR/src/com/s3g/midixy/GestureAutomation.java" \
    "$APP_DIR/src/com/s3g/midixy/GestureGenerator.java" \
    "$APP_DIR/src/com/s3g/midixy/GestureGroupMotion.java" \
    "$APP_DIR/src/com/s3g/midixy/GestureMidiMap.java" \
    "$APP_DIR/src/com/s3g/midixy/RoutPercussionMix.java" \
    "$APP_DIR/src/com/s3g/midixy/RoutInsert.java" \
    "$APP_DIR/src/com/s3g/midixy/RoutInsertDsp.java" \
    "$APP_DIR/src/com/s3g/midixy/RoutInsertRack.java" \
    "$APP_DIR/src/com/s3g/midixy/RoutMixerEq.java" \
    "$APP_DIR/src/com/s3g/midixy/RoutHistory.java" \
    "$APP_DIR/src/com/s3g/midixy/RoutClipboard.java" \
    "$APP_DIR/src/com/s3g/midixy/RoutWaveCapture.java" \
    "$APP_DIR/src/com/s3g/midixy/RoutReverb.java" \
    "$APP_DIR/src/com/s3g/midixy/RoutDrumBus.java" \
    "$APP_DIR/src/com/s3g/midixy/RoutDrumSynth.java" \
    "$APP_DIR/src/com/s3g/midixy/RoutOutputBuffer.java" \
    "$APP_DIR/src/com/s3g/midixy/RoutOutputTrim.java" \
    "$APP_DIR/src/com/s3g/midixy/RoutHighPass.java" \
    "$APP_DIR/src/com/s3g/midixy/RoutNativeDrums.java" \
    "$APP_DIR/src/com/s3g/midixy/TonePages.java" \
    "$APP_DIR/src/com/s3g/midixy/FullFmPatch.java" \
    "$APP_DIR/src/com/s3g/midixy/FullResonPatch.java" \
    "$APP_DIR/src/com/s3g/midixy/FullTablePatch.java" \
    "$APP_DIR/src/com/s3g/midixy/FullNoisePatch.java" \
    "$APP_DIR/src/com/s3g/midixy/RoutDrumPatch.java" \
    "$APP_DIR/src/com/s3g/midixy/RoutDrumPresets.java" \
    "$APP_DIR/src/com/s3g/midixy/RoutDrumFactory.java" \
    "$APP_DIR/src/com/s3g/midixy/RoutPercussionGeometry.java" \
    "$APP_DIR/src/com/s3g/midixy/RoutSpaceProjection.java" \
    "$APP_DIR/src/com/s3g/midixy/RoutBankChannels.java" \
    "$APP_DIR/src/com/s3g/midixy/RoutMidiClock.java" "$APP_DIR/tests/com/s3g/midixy/RoutMidiClockTest.java" \
    "$APP_DIR/src/com/s3g/midixy/RoutMidiNotes.java" \
    "$APP_DIR/src/com/s3g/midixy/RoutModulation.java" "$APP_DIR/src/com/s3g/midixy/RoutBankGroups.java" \
    "$APP_DIR/src/com/s3g/midixy/RoutDj44.java" "$APP_DIR/tests/com/s3g/midixy/RoutDj44Test.java" \
    "$APP_DIR/src/com/s3g/midixy/RoutModulationMixer.java" \
    "$APP_DIR/src/com/s3g/midixy/RoutSynthGeometry.java" \
    "$APP_DIR/src/com/s3g/midixy/RoutVoronoi.java" \
    "$APP_DIR/src/com/s3g/midixy/LowformPatch.java" \
    "$APP_DIR/src/com/s3g/midixy/MembraneKickPatch.java" \
    "$APP_DIR/src/com/s3g/midixy/MediumMaterial.java" \
    "$APP_DIR/src/com/s3g/midixy/MediumPatch.java" \
    "$APP_DIR/src/com/s3g/midixy/RoutMedium.java" \
    "$APP_DIR/src/com/s3g/midixy/ClubPatches.java" \
    "$APP_DIR/src/com/s3g/midixy/ScannedPatch.java" \
    "$APP_DIR/src/com/s3g/midixy/RoutSynthPresets.java" \
    "$APP_DIR/src/com/s3g/midixy/RoutPercLink.java" \
    "$APP_DIR/src/com/s3g/midixy/RoutSynth.java" \
    "$APP_DIR/src/com/s3g/midixy/RoutSynthBankFx.java" \
    "$APP_DIR/src/com/s3g/midixy/RoutSynthVoices.java" \
    "$APP_DIR/src/com/s3g/midixy/RoutPercussion.java" \
    "$APP_DIR/src/com/s3g/midixy/RoutSliceSample.java" \
    "$APP_DIR/src/com/s3g/midixy/RoutWavCues.java" \
    "$APP_DIR/src/com/s3g/midixy/RoutSampler.java" \
    "$APP_DIR/src/com/s3g/midixy/RoutSampleStarts.java" \
    "$APP_DIR/src/com/s3g/midixy/RoutCycleReader.java" \
    "$APP_DIR/src/com/s3g/midixy/RoutFormantVoice.java" \
    "$APP_DIR/src/com/s3g/midixy/RoutSampleStrike.java" \
    "$APP_DIR/src/com/s3g/midixy/RoutSliceVoice.java" \
    "$APP_DIR/src/com/s3g/midixy/RoutParameterClips.java" \
    "$APP_DIR/src/com/s3g/midixy/GestureEngine.java" \
    "$APP_DIR/src/com/s3g/midixy/GestureScenes.java" \
    "$APP_DIR/src/com/s3g/midixy/RoutSceneChain.java" \
    "$APP_DIR/tests/com/s3g/midixy/RoutPercLinkTest.java" \
    "$APP_DIR/tests/com/s3g/midixy/GestureEngineTest.java" \
    "$APP_DIR/tests/com/s3g/midixy/GestureBankTest.java" "$APP_DIR/tests/com/s3g/midixy/RoutBankGroupsTest.java" \
    "$APP_DIR/tests/com/s3g/midixy/RoutModulationTest.java" \
    "$APP_DIR/tests/com/s3g/midixy/RoutInsertTest.java" \
    "$APP_DIR/tests/com/s3g/midixy/RoutPercussionTest.java" \
    "$APP_DIR/tests/com/s3g/midixy/RoutSamplerTest.java"

java -cp "$BUILD_DIR" com.s3g.midixy.RoutPercLinkTest
java -cp "$BUILD_DIR" com.s3g.midixy.GestureEngineTest
java -cp "$BUILD_DIR" com.s3g.midixy.RoutBankGroupsTest
java -cp "$BUILD_DIR" com.s3g.midixy.RoutDj44Test
java -cp "$BUILD_DIR" com.s3g.midixy.RoutMidiClockTest
java -cp "$BUILD_DIR" com.s3g.midixy.GestureBankTest
java -cp "$BUILD_DIR" com.s3g.midixy.RoutModulationTest
java -cp "$BUILD_DIR" com.s3g.midixy.RoutSamplerTest
if [[ "$(uname -s)" == Darwin ]]; then
    jni_system=darwin
    native_library=librout_drums.dylib
    native_link=(-dynamiclib)
else
    jni_system=linux
    native_library=librout_drums.so
    native_link=(-shared -fPIC)
fi
rout_test_java="${JAVA_HOME:-}"
if [[ -z "$rout_test_java" ]]; then
    rout_test_java="$(dirname "$(dirname "$(readlink -f "$(command -v javac)")")")"
fi
"${CXX:-c++}" -std=c++17 -O2 "${native_link[@]}" \
    -I"$rout_test_java/include" -I"$rout_test_java/include/$jni_system" \
    "$APP_DIR/native/RoutNativeDrums.cpp" -o "$BUILD_DIR/$native_library"
java -cp "$BUILD_DIR" com.s3g.midixy.RoutInsertTest
java -Djava.library.path="$BUILD_DIR" -cp "$BUILD_DIR" com.s3g.midixy.RoutPercussionTest
