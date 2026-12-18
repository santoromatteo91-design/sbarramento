#!/usr/bin/env bash
# Installa varie versioni di Sbarramento con l'app Installatore (come fa un browser o Archivio)
# e registra cosa decide il controllo di sicurezza di Google.
set -u
DIR="$(cd "$(dirname "$0")" && pwd)"
PKG=io.github.santoromatteo91.sbarramento
INS=io.github.santoromatteo91.sbarramento.installatore
OUT="$PWD/risultati"; mkdir -p "$OUT"
ash() { adb shell "$@" 2>&1 | tr -d '\r'; }
dump() { adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1; adb exec-out cat /sdcard/ui.xml > "$OUT/ui.xml" 2>/dev/null; }
testi() { python3 "$DIR/trova.py" "$OUT/ui.xml" x elenco 2>/dev/null | sed 's/^\[[^ ]* *//'; }
tocca() { dump; local xy; xy=$(python3 "$DIR/trova.py" "$OUT/ui.xml" "$1" 0 2>/dev/null) && { adb shell input tap $xy; return 0; }; return 1; }
sblocca() { for t in "Wait" "Attendi" "OK"; do tocca "$t" > /dev/null 2>&1; done; }

echo "=== Android $(ash getprop ro.build.version.release) (API $(ash getprop ro.build.version.sdk))"
sleep 60
sblocca
ash "input keyevent 82"; ash "wm dismiss-keyguard"
adb install -r installatore.apk 2>&1 | tail -1
ash "appops set $INS REQUEST_INSTALL_PACKAGES allow"

for f in b6.apk b10.apk; do
  echo
  echo "########## $f"
  ash "pm uninstall $PKG" > /dev/null
  adb shell "run-as $INS sh -c 'mkdir -p files; rm -f files/*.apk; cat > files/$f'" < $f
  adb logcat -c
  adb shell am force-stop $INS
  adb shell am start -n $INS/com.example.sbarramento.installatore.MainActivity --es file_interno $f > /dev/null 2>&1
  sleep 8
  sblocca
  for t in "Install" "Installa" "Update" "Aggiorna"; do tocca "$t" && break; done
  sleep 20
  adb shell am start -n $INS/com.example.sbarramento.installatore.MainActivity > /dev/null 2>&1
  sleep 3
  dump; testi | grep -E "^(Esito|Motivo|Installata|Android ha)" | head -4
  echo "installata: $(ash "dumpsys package $PKG" | grep -m1 versionCode)"
  adb logcat -d > "$OUT/logcat_$f.txt"
  echo "--- righe del registro legate all'installazione"
  grep -iE "sbarramento|verif|vmdl|not allowed|unknown.?source|PackageInstaller|InstallPackageHelper|DeveloperVerification" "$OUT/logcat_$f.txt" | grep -viE "chimera|IntentFilter|AppLinks|ConsentVerifier|Dynamite|DomainVerif|AttestationVerif|Verification of void|uiautomator|run-as|frosting|IQ: Attempting|ImeTracker|ActivityTaskManager|WindowManager|CoreBackPreview|InputMethod|ziparchive|nativeloader|ProfileInstaller" | cut -c19-320 | head -60
done
echo "=== fine"
exit 0
