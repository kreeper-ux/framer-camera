#!/bin/bash
# Прогон на эмуляторе: tools/emulator.sh <класс теста> <папка>. Ставит приложение, запускает тест, складывает снимки и журнал в out/<папка>.
set -x
TEST=$1; OUT=out/$2
mkdir -p $OUT
adb wait-for-device
adb shell settings put global window_animation_scale 1
adb install -r -g app/build/outputs/apk/debug/app-debug.apk
adb install -r -g app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
# Служебные окна эмулятора не должны перекрывать приложение.
adb shell settings put global hide_error_dialogs 1
sleep 25
adb logcat -c
python3 tools/steer.py > $OUT/steer.log 2>&1 &
STEER=$!
timeout 400 adb shell am instrument -w -r -e class app.rakurs.$TEST app.rakurs.camera.test/androidx.test.runner.AndroidJUnitRunner > $OUT/instrument.log 2>&1
kill $STEER
adb logcat -d > $OUT/logcat.txt
grep -E "RAKURS|AndroidRuntime|FATAL" $OUT/logcat.txt > $OUT/app.log
adb pull /sdcard/Android/data/app.rakurs.camera/files/shots $OUT/ || true
adb pull /sdcard/Pictures/Rakurs $OUT/gallery || true
tail -40 $OUT/instrument.log
tail -60 $OUT/steer.log
cut -c1-220 $OUT/app.log | tail -120
grep -q "^OK (" $OUT/instrument.log
