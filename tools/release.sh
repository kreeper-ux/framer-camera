#!/bin/bash
# Проверка релизного APK (после сжатия кода R8): запуск, поиск кадра, снимок, сохранение. Координаты для pixel_6.
set -x
OUT=out/release; mkdir -p $OUT
adb wait-for-device
adb shell settings put global hide_error_dialogs 1
adb install -r -g app/build/outputs/apk/release/app-release.apk
sleep 25
adb logcat -c
snap() { adb exec-out screencap -p > $OUT/$1.png; }
adb shell am start -W -n app.rakurs.camera/app.rakurs.MainActivity
sleep 8; snap 1_camera
adb shell input tap 152 2072; sleep 8; snap 2_frame
adb shell input tap 540 2072; sleep 12; snap 3_editor
adb shell input tap 905 2253; sleep 8; snap 4_saved
adb logcat -d > $OUT/logcat.txt
grep -E "FATAL EXCEPTION|AndroidRuntime: |MissingPermission|NoSuchMethod|ClassNotFound" $OUT/logcat.txt | grep -vE "START com|Calling main|default boot|lock profiling" > $OUT/app.log
adb shell find /sdcard/Pictures/Rakurs -type f > $OUT/instrument.log
cat $OUT/app.log $OUT/instrument.log
# Чёрный экран вместо камеры сжимается почти в ноль, живая картинка занимает сотни килобайт.
for f in 1_camera 2_frame 4_saved; do
  [ "$(stat -c %s $OUT/$f.png)" -gt 250000 ] || { echo "Превью пустое: $f"; exit 1; }
done
grep -q Rakurs_ $OUT/instrument.log && ! grep -q "FATAL EXCEPTION" $OUT/app.log
