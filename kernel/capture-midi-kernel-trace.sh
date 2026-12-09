#!/bin/zsh
set -euo pipefail

SCRIPT_DIR="${0:A:h}"
APP_DIR="${SCRIPT_DIR:h}"
SERIAL="${ANDROID_SERIAL:-}"
if [[ -z "$SERIAL" ]]; then
    print -u2 "Set ANDROID_SERIAL to the SM-T700 device shown by adb devices."
    exit 1
fi
TRACE_ROOT="${SMT700_TRACE_ROOT:-$APP_DIR/build/kernel-traces}"
STAMP="$(date +%Y%m%d-%H%M%S)"
TRACE_DIR="$TRACE_ROOT/$STAMP"
MONITOR="$APP_DIR/build/macos_midi_monitor"
CONTROL="/sys/kernel/debug/dynamic_debug/control"
DEBUG_READY=0

TRACE_FUNCTIONS=(
    f_midi_in_trigger
    exynos_ss_udc_ep_queue
    exynos_ss_udc_start_req
    exynos_ss_udc_complete_request
    exynos_ss_udc_xfer_complete
    exynos_ss_udc_handle_depevt
)

cleanup() {
    local function_name

    if (( DEBUG_READY )); then
        for function_name in $TRACE_FUNCTIONS; do
            adb -s "$SERIAL" shell \
                "printf '%s\\n' 'func $function_name -pfl' > $CONTROL" \
                >/dev/null 2>&1 || true
        done
    fi
    adb -s "$SERIAL" unroot >/dev/null 2>&1 || true
}
trap cleanup EXIT INT TERM

if ! adb -s "$SERIAL" get-state >/dev/null 2>&1; then
    print -u2 "SM-T700 $SERIAL is not visible to ADB. Select MIDI USB mode and enable USB debugging."
    exit 1
fi

root_result="$(adb -s "$SERIAL" root 2>&1 || true)"
print -- "$root_result"
adb -s "$SERIAL" wait-for-device
if [[ "$(adb -s "$SERIAL" shell id -u | tr -d '\r')" != "0" ]]; then
    print -u2 "Enable Developer options > Rooted debugging, then run this script again."
    exit 1
fi

adb -s "$SERIAL" shell \
    "if [ ! -e $CONTROL ]; then mount -t debugfs debugfs /sys/kernel/debug; fi"
if ! adb -s "$SERIAL" shell "test -r $CONTROL -a -w $CONTROL"; then
    print -u2 "Dynamic Debug control is not available at $CONTROL."
    exit 1
fi

for function_name in $TRACE_FUNCTIONS; do
    adb -s "$SERIAL" shell \
        "printf '%s\\n' 'func $function_name +pfl' > $CONTROL"
done
DEBUG_READY=1

mkdir -p "$TRACE_DIR"

if [[ ! -x "$MONITOR" || "$APP_DIR/scripts/macos_midi_monitor.mm" -nt "$MONITOR" ]]; then
    xcrun clang++ -std=c++17 -framework Foundation -framework CoreMIDI \
        "$APP_DIR/scripts/macos_midi_monitor.mm" -o "$MONITOR"
fi

adb -s "$SERIAL" shell \
    "echo '<6>s3g_midi_trace_begin_$STAMP' > /dev/kmsg" || true
adb -s "$SERIAL" shell input keyevent KEYCODE_WAKEUP || true
adb -s "$SERIAL" shell wm dismiss-keyguard || true

set +e
"$MONITOR" 12 >"$TRACE_DIR/coremidi.txt" 2>&1 &
monitor_pid=$!
sleep 1
adb -s "$SERIAL" shell am force-stop com.s3g.midixy
adb -s "$SERIAL" shell am start -n com.s3g.midixy/.MainActivity \
    --ez midi_test true >"$TRACE_DIR/activity-start.txt" 2>&1
wait "$monitor_pid"
monitor_status=$?
set -e

adb -s "$SERIAL" shell dmesg >"$TRACE_DIR/dmesg.txt"
adb -s "$SERIAL" logcat -d -s S3GMidiXY:I '*:S' \
    >"$TRACE_DIR/app-logcat.txt"
adb -s "$SERIAL" shell dumpsys midi >"$TRACE_DIR/dumpsys-midi.txt"

print "CoreMIDI monitor exit: $monitor_status"
print "Trace saved to: $TRACE_DIR"
print "Turn Developer options > Rooted debugging back off after the ADB daemon returns to non-root mode."
