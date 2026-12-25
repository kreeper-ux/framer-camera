#!/bin/bash
# Прогон на эмуляторе: ставит приложение, запускает тест, складывает снимки и журнал в out/.
set -x
mkdir -p out
adb wait-for-device
adb shell settings put global window_animation_scale 1
adb install -r -g app/build/outputs/apk/debug/app-debug.apk
adb install -r -g app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb logcat -c
python3 tools/steer.py > out/steer.log 2>&1 &
STEER=$!
# Ждём рамку и пишем экран: по записи измеряется, не плавает ли она.
(until adb logcat -d -s RAKURS:I | grep -q "BOX GUIDING"; do sleep 0.2; done
 adb shell screenrecord --time-limit 9 --bit-rate 16000000 /sdcard/swing.mp4) &
timeout 400 adb shell am instrument -w -r app.rakurs.camera.test/androidx.test.runner.AndroidJUnitRunner > out/instrument.log 2>&1
kill $STEER
adb logcat -d > out/logcat.txt
grep -E "RAKURS|AndroidRuntime|FATAL" out/logcat.txt > out/app.log
adb pull /sdcard/swing.mp4 out/ || true
adb pull /sdcard/Android/data/app.rakurs.camera/files/shots out/ || true
tail -40 out/instrument.log
tail -60 out/steer.log
cut -c1-220 out/app.log | tail -120
grep -q "^OK (" out/instrument.log
