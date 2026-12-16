#!/usr/bin/env bash
# Run only on a fresh isolated CI emulator, never on a connected user device.
set -euo pipefail
output=${1:?evidence directory is required}
fixture="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
mkdir -p "$output"
git rev-parse HEAD > "$output/source.txt"
work="$(mktemp -d "${RUNNER_TEMP:?}/local-timer.XXXXXXXX")"
mkdir -p "$work/classes" "$work/dex"
export ANDROID_USER_HOME="$work/android"
export ANDROID_AVD_HOME="$ANDROID_USER_HOME/avd"
mkdir -p "$ANDROID_AVD_HOME"
adb="$ANDROID_HOME/platform-tools/adb"
emulator="$ANDROID_HOME/emulator/emulator"
sdk="$ANDROID_HOME/cmdline-tools/latest/bin"
javac --release 8 -cp "$ANDROID_HOME/platforms/android-34/android.jar" \
  -d "$work/classes" "$fixture/TimerProbe.java"
jar -cf "$work/fixture.jar" -C "$work/classes" .
"$ANDROID_HOME/build-tools/35.0.0/d8" --min-api 29 --lib "$ANDROID_HOME/platforms/android-34/android.jar" \
  --output "$work/dex" "$work/fixture.jar"
printf '%s\n' no | "$sdk/avdmanager" create avd --name LocalTimer34 --package 'system-images;android-34;default;x86_64'
"$emulator" @LocalTimer34 -port 5554 -no-window -no-audio -no-snapshot -no-boot-anim -gpu swiftshader > "$output/emulator.log" 2>&1 &
emulator_pid=$!
trap 'kill "$emulator_pid" 2>/dev/null || true' EXIT
"$adb" start-server
export ANDROID_SERIAL=emulator-5554
timeout 170 "$adb" wait-for-device
test "$(timeout 5 "$adb" shell getprop ro.kernel.qemu | tr -d '\r')" = 1
deadline=$((SECONDS + 180))
until [[ "$(timeout 5 "$adb" shell getprop sys.boot_completed | tr -d '\r')" = 1 ]]; do
  kill -0 "$emulator_pid"
  ((SECONDS < deadline))
  sleep 2
done
"$adb" shell getprop ro.build.fingerprint > "$output/device.txt"
"$adb" shell cmd connectivity airplane-mode enable
"$adb" shell svc wifi disable
"$adb" shell svc data disable
"$adb" push "$work/dex/classes.dex" /data/local/tmp/netevolve-local-timer.dex
remote_trace=/data/misc/perfetto-traces/netevolve-local-timer.pftrace
timeout 35 "$adb" shell perfetto --background-wait --txt -c - -o "$remote_trace" \
  < "$fixture/sched.pbtxt" > "$output/trace-start.txt" 2>&1
timeout 20 "$adb" shell CLASSPATH=/data/local/tmp/netevolve-local-timer.dex \
  app_process /system/bin org.netevolve.localtimer.TimerProbe | tee "$output/marks.txt"
python3 "$fixture/verify_marks.py" "$output/marks.txt" | tee "$output/verdict.txt"
python3 "$fixture/trace_query.py" "$output/marks.txt" > "$output/thread-windows.sql"
# The configured capture flushes after 12 seconds.
sleep 12
timeout 20 "$adb" pull "$remote_trace" "$output/scheduler.pftrace"
test -s "$output/scheduler.pftrace"
