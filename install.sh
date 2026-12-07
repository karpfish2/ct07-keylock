#!/bin/bash
# Установка KeyLock в /system/priv-app на CT07 (LineageOS, adb root).
# Приложение не запускается как обычное: после push нужна перезагрузка.
set -euo pipefail
DIR="$(cd "$(dirname "$0")" && pwd)"
APK="$DIR/build/app.apk"

[ -f "$APK" ] || "$DIR/build.sh"

adb root
adb wait-for-device
adb remount
adb shell mkdir -p /system/priv-app/KeyLock
adb push "$APK" /system/priv-app/KeyLock/KeyLock.apk
adb shell chmod 644 /system/priv-app/KeyLock/KeyLock.apk
echo "• установлено; перезагружаю"
adb reboot
