#!/usr/bin/env bash
# Installa la build vecchia, accende un blocco (VPN attiva) e poi installa sopra la build nuova.
set -u
PKG=com.example.sbarramento
ash() { adb shell "$@" 2>&1 | tr -d '\r'; }
echo "=== Android $(ash getprop ro.build.version.release) (API $(ash getprop ro.build.version.sdk))"
adb root > /dev/null 2>&1; sleep 3; adb wait-for-device

echo "=== 1. installo la build vecchia"
adb install -g vecchia.apk 2>&1 | tail -2
echo "versione installata: $(ash "dumpsys package $PKG" | grep -m1 versionCode)"

echo "=== 2. blocco attivo con la build vecchia (VPN accesa)"
ADESSO=$(ash "date +%s"); FINE=$(( (ADESSO + 3600) * 1000 ))
cat > /tmp/prefs.xml <<XML
<?xml version='1.0' encoding='utf-8' standalone='yes' ?>
<map>
    <string name="moduli_v3">[{"id":1,"nomeSito":"Planetwin365","nota":"","domini":["planetwin365.it"],"app":[],"durataMinuti":60,"bloccoAttivo":true,"fineBloccoMs":$FINE,"svegliaAttiva":true,"intervalloSvegliaMin":15,"prossimaSvegliaMs":0}]</string>
</map>
XML
adb shell "run-as $PKG sh -c 'mkdir -p shared_prefs; cat > shared_prefs/sbarramento.xml'" < /tmp/prefs.xml
ash "appops set $PKG ACTIVATE_VPN allow"
adb shell am start -W -n $PKG/.MainActivity > /dev/null 2>&1
sleep 12
echo "tunnel con la build vecchia: $(ash "ip -o link show" | grep -c "tun[0-9]")"

echo "=== 3. installo sopra la build nuova (come farebbe il telefono)"
adb push nuova.apk /data/local/tmp/nuova.apk > /dev/null 2>&1
echo "--- pm install -r (utente normale)"
ash "su shell pm install -r /data/local/tmp/nuova.apk"
echo "versione installata: $(ash "dumpsys package $PKG" | grep -m1 versionCode)"
adb logcat -d | grep -iE "INSTALL_FAILED|PackageInstaller.*(fail|error)|Failed to (install|scan)|PackageManager.*(fail|Couldn)" | grep -i -E "sbarramento|INSTALL_FAILED" | tail -15

echo "=== 4. l'app nuova parte e conserva i dati?"
adb shell am start -W -n $PKG/.MainActivity > /dev/null 2>&1
sleep 10
echo "processo: $(ash "pidof $PKG")"
echo "preferenze: $(ash "run-as $PKG cat shared_prefs/sbarramento.xml" | tr -d '\n' | cut -c1-200)"
echo "tunnel con la build nuova: $(ash "ip -o link show" | grep -c "tun[0-9]")"
adb logcat -d | grep -E "FATAL EXCEPTION|Sbarramento: " | tail -12
echo "=== fine"
exit 0
