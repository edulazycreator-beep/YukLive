O=/tmp/out; mkdir -p $O; exec > >(tee $O/jalan.txt) 2>&1
adb root >/dev/null 2>&1; sleep 3; adb wait-for-device; adb shell wm density 444
adb shell settings put secure immersive_mode_confirmations confirmed; adb shell settings put global hide_error_dialogs 1
adb logcat -G 16M; adb logcat -c; (adb logcat -v time > /tmp/logcat.txt 2>/dev/null &)
adb install -r designer/build/outputs/apk/debug/*.apk | tail -1; adb install -r designer/build/outputs/apk/androidTest/debug/*.apk | tail -1
timeout 500 adb shell am instrument -w com.wartamimi.opgdesigner.debug.test/androidx.test.runner.AndroidJUnitRunner | cut -c1-400 | head -80
grep "System.out" /tmp/logcat.txt | sed 's/.*System.out[^:]*: //' | cut -c1-260 | head -90
P=com.wartamimi.opgdesigner
ls -la designer/build/outputs/apk/release/; adb install -r designer/build/outputs/apk/release/*.apk | tail -1
$(ls -d $ANDROID_HOME/build-tools/* | sort -V | tail -1)/apksigner verify --print-certs designer/build/outputs/apk/release/*.apk | head -3
adb install -r -g /tmp/opl/*.apk | tail -1
adb shell cmd locale set-app-locales $P --locales id; adb shell cmd locale set-app-locales com.yuklive.app --locales id
adb push .github/opg/contoh-grafis.opg /sdcard/Download/
timeout 1100 python3 .github/opg/uji.py
grep -E "FATAL|AndroidRuntime|Fatal signal|StrictMode" /tmp/logcat.txt | grep -v "Calling main\|VM exiting\|START com\|Using default\|lock profiling" | head -60
for f in "Grafis 1.opg" "Nama miring.opg"; do adb pull "/sdcard/Download/$f" $O/ >/dev/null 2>&1; done
cp designer/build/outputs/apk/release/*.apk $O/
cd $O && git init -q -b cek-opg-out && git add -A && git -c user.name=ci -c user.email=ci@users.noreply.github.com commit -qm hasil && git push -q -f "https://x-access-token:$GH_TOKEN@github.com/$GITHUB_REPOSITORY.git" cek-opg-out
exit 0
