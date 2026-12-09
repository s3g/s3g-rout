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
    "$APP_DIR/src/com/s3g/midixy/GestureEngine.java" \
    "$APP_DIR/src/com/s3g/midixy/GestureScenes.java" \
    "$APP_DIR/tests/com/s3g/midixy/GestureEngineTest.java" \
    "$APP_DIR/tests/com/s3g/midixy/GestureBankTest.java"

java -cp "$BUILD_DIR" com.s3g.midixy.GestureEngineTest
java -cp "$BUILD_DIR" com.s3g.midixy.GestureBankTest
