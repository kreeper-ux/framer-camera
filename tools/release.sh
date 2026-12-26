#!/bin/bash
# Проверка релизного APK (после сжатия кода R8): приветствие, поиск кадра, снимок, сохранение.
set -x
OUT=out/release; mkdir -p $OUT
adb wait-for-device
adb shell settings put global hide_error_dialogs 1
adb install -r -g app/build/outputs/apk/release/app-release.apk
sleep 25
adb logcat -c
snap() { adb exec-out screencap -p > $OUT/$1.png; }
tap() { python3 tools/tap.py "$1" || { echo "Нет кнопки: $1"; snap error; FAIL=1; }; }
adb shell am start -W -n app.rakurs.camera/app.rakurs.MainActivity
sleep 5; snap 0_welcome
tap "Выбрать аккаунт"; sleep 4; snap 0_account
adb shell am force-stop app.rakurs.camera; sleep 1
adb shell am start --activity-clear-task -n app.rakurs.camera/app.rakurs.MainActivity; sleep 4
tap "Продолжить без аккаунта"; sleep 8; snap 1_camera
tap "Найти лучший кадр"; sleep 8; snap 2_frame
tap "Снять"; sleep 12; snap 3_editor
tap "Сохранить"; sleep 8; snap 4_saved
adb logcat -d > $OUT/logcat.txt
grep -E "FATAL EXCEPTION|AndroidRuntime: " $OUT/logcat.txt | grep -vE "START com|Calling main|default boot|lock profiling" > $OUT/app.log
adb shell find /sdcard/Pictures/Rakurs -type f > $OUT/instrument.log
cat $OUT/app.log $OUT/instrument.log
# Чёрный экран вместо камеры сжимается почти в ноль, живая картинка занимает сотни килобайт.
for f in 1_camera 2_frame 4_saved; do
  [ "$(stat -c %s $OUT/$f.png)" -gt 250000 ] || { echo "Превью пустое: $f"; exit 1; }
done
[ -z "$FAIL" ] && [ "$(grep -c Rakurs_ $OUT/instrument.log)" = 1 ] && ! grep -q "FATAL EXCEPTION" $OUT/app.log
