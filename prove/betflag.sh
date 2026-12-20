#!/usr/bin/env bash
# Prova mirata: blocco di Betflag con il link mobile https://www.betflag.it/mobile/default.aspx
set -u
DIR="$(cd "$(dirname "$0")" && pwd)"
PKG=io.github.santoromatteo91.sbarramento
ACT=$PKG/com.example.sbarramento.MainActivity
OUT="$PWD/risultati"; mkdir -p "$OUT"
URL="https://www.betflag.it/mobile/default.aspx"
ash() { adb shell "$@" 2>&1 | tr -d '\r'; }
log() { echo "[$(date +%H:%M:%S)] $*"; }
risolvi() {
  local out ip
  out=$(ash "su 2000,2000,3003 ping -c 1 -W 1 $1")
  ip=$(echo "$out" | sed -n 's/^PING [^ ]* (\([0-9a-fA-F.:]*\)).*/\1/p' | head -1)
  if [ -n "$ip" ]; then echo "$ip"; else echo "NO"; fi
}
nomi() { for n in betflag.it www.betflag.it m.betflag.it; do printf "%s=%s " $n "$(risolvi $n)"; done; echo; }
dump() { adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1; adb exec-out cat /sdcard/ui.xml > "$OUT/ui.xml" 2>/dev/null; }
testi() { dump; python3 "$DIR/trova.py" "$OUT/ui.xml" x elenco 2>/dev/null | sed 's/^\[[^ ]* *//' | head -${1:-10} | tr '\n' '|' | cut -c1-400; echo; }
chrome() { adb shell am start -a android.intent.action.VIEW -d "$1" com.android.chrome > /dev/null 2>&1; sleep 15; }
tun() { ash "ip -o link show" | grep -c "tun[0-9]"; }

adb root > /dev/null 2>&1; sleep 3; adb wait-for-device
log "Android $(ash getprop ro.build.version.release)"
adb install -r -g app/build/outputs/apk/debug/app-debug.apk 2>&1 | tail -1
ash 'echo "chrome --disable-fre --no-default-browser-check --no-first-run" > /data/local/tmp/chrome-command-line'
ash "am set-debug-app --persistent com.android.chrome" > /dev/null
ash "pm grant com.android.chrome android.permission.POST_NOTIFICATIONS" > /dev/null
for i in $(seq 1 45); do [ "$(risolvi google.com)" != "NO" ] && break; sleep 2; done

log "=== SENZA blocco"
log "nomi: $(nomi)"
chrome "$URL"
log "Chrome $URL -> $(testi 8)"

log "=== Avvio blocco Betflag (30 min, dominio betflag.it)"
ADESSO=$(ash "date +%s"); FINE=$(( (ADESSO + 1800) * 1000 ))
cat > /tmp/prefs.xml <<XML
<?xml version='1.0' encoding='utf-8' standalone='yes' ?>
<map>
    <string name="moduli_v3">[{&quot;id&quot;:4,&quot;nomeSito&quot;:&quot;Betflag&quot;,&quot;nota&quot;:&quot;&quot;,&quot;domini&quot;:[&quot;betflag.it&quot;],&quot;app&quot;:[],&quot;durataMinuti&quot;:30,&quot;bloccoAttivo&quot;:true,&quot;fineBloccoMs&quot;:$FINE,&quot;svegliaAttiva&quot;:false,&quot;intervalloSvegliaMin&quot;:15,&quot;prossimaSvegliaMs&quot;:0}]</string>
</map>
XML
adb shell am force-stop $PKG
adb shell "run-as $PKG sh -c 'mkdir -p shared_prefs; cat > shared_prefs/sbarramento.xml'" < /tmp/prefs.xml
ash "appops set $PKG ACTIVATE_VPN allow"
adb shell am start -W -n $ACT > /dev/null 2>&1
sleep 10
log "tunnel: $(tun)"
log "nomi (primo minuto e mezzo): $(nomi)"
chrome "$URL?a=1"
log "Chrome (primo minuto e mezzo) -> $(testi 6)"

log "attendo che passi il primo minuto e mezzo..."
while [ $(( $(ash "date +%s") - ADESSO )) -lt 110 ]; do sleep 5; done
log "tunnel: $(tun)"
log "nomi (dopo 110 s): $(nomi)"
chrome "$URL?b=2"
log "Chrome (dopo 110 s) -> $(testi 6)"
chrome "https://www.betflag.it/"
log "Chrome home (dopo 110 s) -> $(testi 6)"
chrome "https://example.com/"
log "Chrome example.com (controllo) -> $(testi 4)"

log "=== Registro dell'app"
adb logcat -d -s Sbarramento:I | cut -c19-300 | tail -15
log "=== fine"
exit 0
