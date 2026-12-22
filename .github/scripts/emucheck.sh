#!/usr/bin/env bash
# Installs the debug APK on the emulator, opens it, and saves the system log of any crash.
adb install -r app/build/outputs/apk/debug/app-debug.apk || { echo "install failed"; exit 1; }
adb logcat -c
adb shell am start -W -n com.mawlida.plus/.MainActivity
sleep 12
adb shell pidof com.mawlida.plus > pid.txt || true
adb logcat -d > full-log.txt
adb exec-out screencap -p > screen.png || true
grep -n -E "FATAL EXCEPTION|AndroidRuntime|Process: com.mawlida.plus" -A40 full-log.txt | head -150 > crash.txt || true
echo "=== running pid: $(cat pid.txt)"
echo "=== crash section ==="
cat crash.txt
