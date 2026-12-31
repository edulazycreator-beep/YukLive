O=/tmp/out; mkdir -p $O
P=com.yuklive.app.debug
exec > >(tee -a $O/jalan.txt) 2>&1
kirim() {
  grep -E "CEKHP|AndroidRuntime|FATAL|ophone|NDI|chromium" /tmp/logcat.txt 2>/dev/null | grep -v "ServiceWorker" | cut -c1-3000 > $O/log.txt
  rm -rf $O/layar; timeout 60 adb pull /sdcard/Android/data/$P/files/cek $O/layar > /dev/null 2>&1
  (cd $O && { [ -d .git ] || git init -q -b cek-hp2-out; } && git add -A && git -c user.name=ci -c user.email=ci@users.noreply.github.com commit -q --allow-empty -m "Hasil $(date -u +%H:%M:%S)" && timeout 60 git push -q -f "https://x-access-token:$GH_TOKEN@github.com/$GITHUB_REPOSITORY.git" cek-hp2-out)
}
date -u; echo mulai
adb root >/dev/null 2>&1; sleep 3; adb wait-for-device
adb shell settings put global hide_error_dialogs 1
adb shell settings put secure immersive_mode_confirmations confirmed
adb shell wm density 444
adb shell getprop ro.product.cpu.abilist | tee $O/info.txt
adb install -r -g app/build/outputs/apk/debug/*.apk 2>&1 | tail -1 | tee -a $O/info.txt
adb install -r -g app/build/outputs/apk/androidTest/debug/*.apk 2>&1 | tail -1 | tee -a $O/info.txt
adb shell cmd locale set-app-locales $P --user 0 --locales id | tee -a $O/info.txt
if grep -q aiserver .github/arg.txt 2>/dev/null; then (cd server && go version && go build -mod=vendor -o /tmp/ais . && go build -mod=vendor -o /tmp/palsu ./palsu) 2>&1 | tail -5
  mkdir -p /tmp/aid; printf 'ai.contoh.com\nkata-sandi-uji\n' | /tmp/ais -data /tmp/aid/data.json setup
  python3 -c "import json;p='/tmp/aid/data.json';o=json.load(open(p));o['config'].update(aiBase='http://127.0.0.1:8199',aiKey='sk-uji',elevenBase='http://127.0.0.1:8199',elevenKey='el-uji');json.dump(o,open(p,'w'))"
  (/tmp/palsu > $O/palsu.txt 2>&1 &); (/tmp/ais -data /tmp/aid/data.json -plain 0.0.0.0:8088 > $O/ais.txt 2>&1 &); sleep 1; curl -s localhost:8088/health; fi
(cd .github/situs && python3 -m http.server 8123 > $O/situs.txt 2>&1 &)
ID=$(head -c 400 /dev/urandom | tr -dc 'a-km-z2-9' | head -c 16)
(cd .github/tamu && timeout 1500 node tamu.js $ID $O > $O/tamu.txt 2>&1 &)
mkdir -p /tmp/mtx && (cd /tmp/mtx && U=$(curl -s -H "Authorization: Bearer $GH_TOKEN" https://api.github.com/repos/bluenviron/mediamtx/releases/latest | grep -o 'https://[^"]*linux_amd64.tar.gz' | head -1); curl -sL "$U" | tar xz; printf 'rtmpAddress: :1935\nrtsp: no\nhls: no\nwebrtc: no\nsrt: no\nmoq: no\npathDefaults:\n  record: yes\n  recordPath: /tmp/mtx/rec/%%path/%%Y-%%m-%%d_%%H-%%M-%%S-%%f\npaths:\n  all_others:\n' > c.yml; (./mediamtx c.yml > $O/mtx.txt 2>&1 &))
if grep -q pustaka .github/arg.txt 2>/dev/null; then sudo apt-get install -y -q ffmpeg >/dev/null 2>&1; (timeout 1200 ffmpeg -v error -re -f lavfi -i testsrc=size=1280x720:rate=30 -f lavfi -i sine -c:v libx264 -preset ultrafast -pix_fmt yuv420p -g 30 -c:a aac -f flv rtmp://127.0.0.1:1935/masuk/uji > $O/kirim.txt 2>&1 &); fi
adb logcat -G 16M; adb logcat -c
(adb logcat -v time > /tmp/logcat.txt 2>/dev/null &)
(while [ ! -f /tmp/selesai ]; do sleep 75; [ -f /tmp/selesai ] || kirim; done) > /dev/null 2>&1 &
(
  for i in $(seq 700); do
    PIN=$(grep -o "REMOTE pin=[0-9]*" /tmp/logcat.txt | head -1 | cut -d= -f2)
    [ -n "$PIN" ] && break; [ -f /tmp/selesai ] && break; sleep 2
  done
  [ -n "$PIN" ] && adb forward tcp:18080 tcp:8080 && (cd .github/tamu && timeout 60 node remote.js $PIN $O > $O/remote.txt 2>&1)
) &
date -u; timeout -k 10 1100 adb shell am instrument -w -e class com.yuklive.app.CekHp -e call $ID $(cat .github/arg.txt 2>/dev/null) $P.test/androidx.test.runner.AndroidJUnitRunner 2>&1 | tee $O/uji.txt
date -u; echo "uji selesai"; touch /tmp/selesai
grep -v "chromium\|CCodec\|PhenotypeConf\|Codec2Client\|NetworkScheduler" /tmp/logcat.txt | tail -c 14000000 | gzip > $O/logcat.txt.gz
mkdir -p $O/nisan; for f in $(timeout 20 adb shell ls /data/tombstones 2>/dev/null | tr -d '\r' | grep -v pb); do timeout 60 adb exec-out cat /data/tombstones/$f > $O/nisan/$f.txt; grep -q "yuklive" $O/nisan/$f.txt || rm -f $O/nisan/$f.txt; done
mkdir -p $O/rekaman; for f in $(timeout 20 adb shell ls /sdcard/Movies/OPhoneLive 2>/dev/null | tr -d '\r'); do timeout 60 adb pull "/sdcard/Movies/OPhoneLive/$f" $O/rekaman/ > /dev/null 2>&1; done
timeout 20 adb shell dumpsys gfxinfo $P | head -40 > $O/gfx.txt
pkill mediamtx; sleep 2; sudo apt-get install -y -q ffmpeg >/dev/null 2>&1; for f in $(find /tmp/mtx/rec -type f); do echo "== $f"; ffprobe -v error -show_entries stream=codec_name,profile,width,height,avg_frame_rate,sample_rate,nb_read_packets -count_packets -of compact $f; ffprobe -v error -show_entries format=duration,bit_rate -of compact $f; ffmpeg -v error -ss 4 -i $f -frames:v 1 $O/$(basename $f).jpg; done > $O/siaran.txt 2>&1; 
kirim
pkill -f tamu.js; pkill -f http.server; pkill -f "adb logcat"
exit 0
