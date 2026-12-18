#!/usr/bin/env bash
# Installazione da zero di build 6 e build 10, poi di build 10 con l'app Installatore.
set -u
DIR="$(cd "$(dirname "$0")" && pwd)"
PKG=com.example.sbarramento
INS=com.example.sbarramento.installatore
OUT="$PWD/risultati"; mkdir -p "$OUT"
ash() { adb shell "$@" 2>&1 | tr -d '\r'; }
dump() { adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1; adb exec-out cat /sdcard/ui.xml > "$OUT/ui.xml" 2>/dev/null; }
testi() { python3 "$DIR/trova.py" "$OUT/ui.xml" x elenco 2>/dev/null | sed 's/^\[[^ ]* *//'; }
tocca() { dump; local xy; xy=$(python3 "$DIR/trova.py" "$OUT/ui.xml" "$1" 0 2>/dev/null) && { echo "tocco '$1' in $xy"; adb shell input tap $xy; return 0; }; return 1; }

echo "=== Android $(ash getprop ro.build.version.release) (API $(ash getprop ro.build.version.sdk)) Play Store: $(ash pm list packages com.android.vending | head -1)"
sleep 20
ash "settings put global verifier_verify_adb_installs 1"
ash "settings put global package_verifier_enable 1"
ash "input keyevent 82"; ash "wm dismiss-keyguard"

for b in b6 b10; do
  adb push $b.apk /data/local/tmp/$b.apk > /dev/null 2>&1
  adb logcat -c
  echo "=== installo $b da zero"
  ash "pm install -i com.android.chrome --user 0 /data/local/tmp/$b.apk"
  echo "installata: $(ash "dumpsys package $PKG" | grep -m1 versionCode)"
  adb logcat -d | grep -iE "INSTALL_FAILED|INSTALL_PARSE|PackageManager.*(fail|Couldn)|VerifyApps.*(result|Verdict|BLOCK|REJECT)" | cut -c1-260 | tail -12
  ash "pm uninstall $PKG"
done

echo "=== Installatore"
adb install -r installatore.apk 2>&1 | tail -1
ash "appops set $INS REQUEST_INSTALL_PACKAGES allow"
adb shell "run-as $INS sh -c 'mkdir -p files; cat > files/b10.apk'" < b10.apk
ash "run-as $INS ls -la files"
adb shell am start -n $INS/.MainActivity --es file_interno b10.apk > /dev/null 2>&1
sleep 8
adb exec-out screencap -p > "$OUT/1_conferma.png"
dump; echo "--- sullo schermo:"; testi | head -15
for t in "Install" "Installa" "Update" "Aggiorna"; do tocca "$t" && break; done
sleep 15
adb shell am start -n $INS/.MainActivity > /dev/null 2>&1
sleep 3
adb exec-out screencap -p > "$OUT/2_esito.png"
dump; echo "--- esito sullo schermo:"; testi | head -25
echo "Sbarramento installata: $(ash "dumpsys package $PKG" | grep -m1 versionCode)"
echo "=== fine"
exit 0
