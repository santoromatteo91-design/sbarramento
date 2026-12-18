#!/usr/bin/env bash
# Installazione da zero di build 6 e build 10, come farebbe il telefono (installer = browser).
set -u
PKG=com.example.sbarramento
ash() { adb shell "$@" 2>&1 | tr -d '\r'; }
echo "=== Android $(ash getprop ro.build.version.release) (API $(ash getprop ro.build.version.sdk)) $(ash getprop ro.build.version.incremental) Play Store: $(ash pm list packages com.android.vending | head -1)"
sleep 20
# Fa controllare a Play Protect anche le installazioni da riga di comando.
ash "settings put global verifier_verify_adb_installs 1"
ash "settings put global package_verifier_enable 1"
for b in b6 b10; do
  adb push $b.apk /data/local/tmp/$b.apk > /dev/null 2>&1
  adb logcat -c
  echo "=== installo $b da zero"
  ash "pm install -i com.android.chrome --user 0 /data/local/tmp/$b.apk"
  echo "installata: $(ash "dumpsys package $PKG" | grep -m1 versionCode)"
  adb logcat -d | grep -iE "INSTALL_FAILED|INSTALL_PARSE|PackageManager.*(fail|error|Couldn)|PackageVerifier|Verif|PlayProtect|Play Protect|Finsky.*(Verify|install)|ArtService.*fail" | grep -vE "ScreenshotSync|ChimeraConfig" | cut -c1-260 | tail -25
  echo "=== disinstallo"
  ash "pm uninstall $PKG"
done
echo "=== fine"
exit 0
