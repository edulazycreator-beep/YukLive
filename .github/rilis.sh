O=/tmp/out; mkdir -p $O; exec > >(tee $O/jalan.txt) 2>&1
adb root >/dev/null 2>&1; sleep 3; adb wait-for-device; adb shell wm density 444
adb shell settings put secure immersive_mode_confirmations confirmed; adb shell settings put global hide_error_dialogs 1
ls -la app/build/outputs/apk/web/release/*; adb install -r -g app/build/outputs/apk/web/release/*.apk | tail -1
adb shell dumpsys package com.yuklive.app | grep -E "versionCode|versionName|primaryCpuAbi"
adb push .github/tembus.png /sdcard/Download/
adb logcat -G 16M; adb logcat -c; (adb logcat -v time > /tmp/logcat.txt 2>/dev/null &)
timeout 1300 python3 .github/uji.py
grep -E "FATAL|AndroidRuntime|UnsatisfiedLink|ClassNotFound|NoSuchMethod|Fatal signal" /tmp/logcat.txt | grep -v "Calling main\|VM exiting\|START com\|Using default\|lock profiling" | head -40
for f in $(adb shell ls /sdcard/Movies/OPhoneLive 2>/dev/null | tr -d '\r'); do adb pull "/sdcard/Movies/OPhoneLive/$f" $O/ >/dev/null 2>&1; done
grep -v chromium /tmp/logcat.txt | tail -c 8000000 | gzip > $O/logcat.txt.gz
cd $O && git init -q -b cek-hp3-out && git add -A && git -c user.name=ci -c user.email=ci@users.noreply.github.com commit -qm hasil && git push -q -f "https://x-access-token:$GH_TOKEN@github.com/$GITHUB_REPOSITORY.git" cek-hp3-out
exit 0
