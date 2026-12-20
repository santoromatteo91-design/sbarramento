#!/usr/bin/env bash
# Prova completa di Sbarramento su un emulatore Android.
# Non si ferma al primo errore: annota tutto in risultati/prova.log e risultati/esiti.txt.
set -u

DIR="$(cd "$(dirname "$0")" && pwd)"
PKG=io.github.santoromatteo91.sbarramento
APK="${APK:-app/build/outputs/apk/debug/app-debug.apk}"
OUT="${OUT:-$PWD/risultati}"
mkdir -p "$OUT"
LOG="$OUT/prova.log"
ESITI="$OUT/esiti.txt"
: > "$LOG"
: > "$ESITI"

log()   { echo "[$(date +%H:%M:%S)] $*" | tee -a "$LOG"; }
esito() { echo "$1 | $2" >> "$ESITI"; log ">>> $1 | $2"; }
ash()   { adb shell "$@" 2>&1 | tr -d '\r'; }
foto()  { adb exec-out screencap -p > "$OUT/$1.png" 2>/dev/null; log "foto: $1"; }
secondi() { python3 -c "print(round($2 - $1, 1))"; }

diventa_root() {
  adb root > /dev/null 2>&1
  sleep 3
  adb wait-for-device
}

# ---------- rete ----------

# Identità con cui lanciare i comandi di rete: utente, gruppo e gruppo "inet" (3003),
# come una vera app con il permesso Internet.
chi() { case "$1" in shell) echo "2000,2000,3003" ;; *) echo "$1,$1,3003" ;; esac; }

# risolvi CHI NOME -> indirizzo IP, oppure "NO(...)" se il nome non si risolve
risolvi() {
  local out ip
  out=$(ash "su $(chi $1) ping -c 1 -W 1 $2")
  ip=$(echo "$out" | sed -n 's/^PING [^ ]* (\([0-9a-fA-F.:]*\)).*/\1/p' | head -1)
  if [ -n "$ip" ]; then echo "$ip"; else echo "NO($(echo "$out" | head -1 | cut -c1-70))"; fi
}

NC_Z=1
# tcp CHI HOST PORTA -> "rc=0 in 0.3s" (0 = connessione riuscita)
tcp() {
  local t0 t1 out
  t0=$(date +%s.%N)
  if [ "$NC_Z" = 1 ]; then
    out=$(ash "su $(chi $1) sh -c 'nc -z -w 6 $2 $3 >/dev/null 2>&1; echo rc=\$?'")
  else
    out=$(ash "su $(chi $1) sh -c 'echo | nc -w 6 -q 1 $2 $3 >/dev/null 2>&1; echo rc=\$?'")
  fi
  t1=$(date +%s.%N)
  echo "$(echo "$out" | tr '\n' ' ')in $(secondi "$t0" "$t1")s"
}

stato_rete() {
  log "--- interfacce"
  ash "ip -o addr show" | grep -vE " lo |dummy|sit0|ip6tnl" | tee -a "$LOG" > /dev/null
  log "--- regole di instradamento"
  ash "ip rule" | tee -a "$LOG" > /dev/null
  log "--- rotte verso tun"
  ash "ip route show table all" | grep -E "tun|unreachable" | head -40 | tee -a "$LOG" > /dev/null
  ash "ip -6 route show table all" | grep -E "tun|unreachable" | head -20 | tee -a "$LOG" > /dev/null
  log "--- reti (dumpsys connectivity)"
  ash "dumpsys connectivity" | grep -E "NetworkAgentInfo|VPN|DnsAddresses|PrivateDns" | cut -c1-600 | head -30 | tee -a "$LOG" > /dev/null
}

tun_presente() { ash "ip -o link show" | grep -c "tun[0-9]"; }

# ---------- schermo ----------

dump() {
  local i
  for i in 1 2 3 4 5 6; do
    if adb shell uiautomator dump /sdcard/ui.xml 2>&1 | grep -q "dumped"; then
      adb exec-out cat /sdcard/ui.xml > "$OUT/ui.xml" 2>/dev/null && return 0
    fi
    sleep 0.4
  done
  return 1
}
coord() { python3 "$DIR/trova.py" "$OUT/ui.xml" "$1" "${2:-0}"; }
tocca() {
  local xy
  dump || { log "lettura dello schermo fallita cercando '$1'"; return 1; }
  xy=$(coord "$1" "${2:-0}") || { log "'$1' non trovato sullo schermo"; python3 "$DIR/trova.py" "$OUT/ui.xml" x elenco | head -40 >> "$LOG"; return 1; }
  log "tocco '$1' in $xy"
  adb shell input tap $xy
}

# pagina_contiene TESTO... -> vero se sullo schermo compare almeno uno dei testi
pagina_contiene() {
  local t i
  for i in 1 2 3; do
    if dump; then
      for t in "$@"; do
        [ "$(coord "$t" conta 2>/dev/null || echo 0)" -ge 1 ] 2>/dev/null && return 0
      done
    fi
    sleep 2
  done
  return 1
}
apri_chrome() { adb shell am start -a android.intent.action.VIEW -d "$1" com.android.chrome > /dev/null 2>&1; }
testi_schermo() { python3 "$DIR/trova.py" "$OUT/ui.xml" x elenco 2>/dev/null | sed 's/^\[[^ ]* *//' | head -${1:-8} | tr '\n' '|' | cut -c1-300; }
# primo indirizzo che l'app dice di aver trovato per i siti bloccati
ip_app() { adb logcat -d -s Sbarramento:I 2>/dev/null | grep "indirizzi dei siti bloccati" | tail -1 | grep -oE "[0-9]+\.[0-9]+\.[0-9]+\.[0-9]+" | head -1; }

app_viva() { ash "pidof $PKG"; }
errore_app() { ash "run-as $PKG cat files/ultimo_errore.txt" | grep -v "No such file" | head -30; }
controlla_errore() {
  local e
  e=$(errore_app)
  if [ -n "$e" ]; then
    esito FAIL "$1: l'app ha registrato un errore"
    echo "$e" >> "$LOG"
    ash "run-as $PKG rm -f files/ultimo_errore.txt" > /dev/null
  else
    esito OK "$1: nessun errore registrato"
  fi
}

scrivi_prefs() {
  python3 - "$1" > /tmp/prefs.xml <<'EOF'
import sys
from xml.sax.saxutils import escape
print("<?xml version='1.0' encoding='utf-8' standalone='yes' ?>")
print("<map>")
print('    <string name="moduli_v3">' + escape(sys.argv[1]) + "</string>")
print("</map>")
EOF
  adb shell am force-stop $PKG
  adb shell "run-as $PKG sh -c 'mkdir -p shared_prefs; cat > shared_prefs/sbarramento.xml'" < /tmp/prefs.xml
  log "preferenze scritte: $(ash "run-as $PKG cat shared_prefs/sbarramento.xml" | tr -d '\n' | cut -c1-260)"
}

notifiche() { ash "dumpsys notification --noredact" | grep -E "android\.(title|text)=" | sed 's/^ *//' | sort -u; }
salva_logcat() {
  adb logcat -d -v threadtime > "$OUT/logcat_completo_$1.txt" 2>/dev/null
  grep -E "Sbarramento|AndroidRuntime|FATAL|$PKG" "$OUT/logcat_completo_$1.txt" | tail -n 1500 > "$OUT/logcat_app_$1.txt"
  grep -iE " Vpn|VpnService|vpndialogs|DnsManager|PrivateDns|resolv|netd " "$OUT/logcat_completo_$1.txt" | tail -n 600 > "$OUT/logcat_rete_$1.txt"
  gzip -9 -c "$OUT/logcat_completo_$1.txt" > "$OUT/logcat_$1.txt.gz"
}

# =====================================================================
log "=== 0. Preparazione"
adb wait-for-device
diventa_root
adb logcat -G 16M > /dev/null 2>&1
log "Android $(ash getprop ro.build.version.release) (API $(ash getprop ro.build.version.sdk)), $(ash getprop ro.product.model)"
log "strumenti: $(ash 'which ping nc curl wget su' | tr '\n' ' ')"
adb install -r -g "$APK" 2>&1 | tail -1 | tee -a "$LOG"
ash "settings put global private_dns_mode opportunistic" > /dev/null
ash "input keyevent 82" > /dev/null
ash "wm dismiss-keyguard" > /dev/null

# Le prove di rete girano come utente "shell": passa dalla VPN come le app, ma Android 15
# non gli toglie la rete quando è "in secondo piano" (cosa che fa con le app non aperte).
U=shell
UID_APP=$(ash "stat -c %u /data/data/$PKG")
log "uid di Sbarramento: $UID_APP"

# =====================================================================
log "=== 1. Rete senza blocco"
for i in $(seq 1 45); do
  case "$(risolvi $U google.com)" in NO*) sleep 2 ;; *) break ;; esac
done
log "rete dell'emulatore pronta dopo $(( (i - 1) * 2 )) s"
for n in google.com planetwin365.it www.planetwin365.it lottomatica.it sisal.it betflag.it wikipedia.org; do
  log "DNS $n -> $(risolvi $U $n)"
done
IP_G=$(risolvi $U google.com)
IP_PW=$(risolvi $U planetwin365.it)
IP_PWW=$(risolvi $U www.planetwin365.it)
r=$(tcp $U google.com 443); log "TCP google.com:443 -> $r"
case "$r" in rc=0*) ;; *) NC_Z=0; r=$(tcp $U google.com 443); log "TCP (secondo metodo) google.com:443 -> $r";; esac
case "$r" in rc=0*) esito OK "rete di base funzionante" ;; *) esito FAIL "rete di base: google.com:443 non raggiungibile ($r)" ;; esac
case "$IP_PW" in NO*) esito FAIL "planetwin365.it non si risolve nemmeno senza blocco: prove sugli indirizzi saltate" ;; *)
  r=$(tcp $U $IP_PW 443); log "TCP $IP_PW:443 (planetwin, senza blocco) -> $r"
  case "$r" in rc=0*) esito OK "senza blocco il sito è raggiungibile" ;; *) esito INFO "senza blocco il sito non risponde su 443 ($r)" ;; esac ;;
esac
ash "settings put global private_dns_specifier dns.google"; ash "settings put global private_dns_mode hostname"
sleep 15
a=$(risolvi $U example.org)
case "$a" in NO*) DOT_OK=0; log "controllo: su questo emulatore il DNS privato fisso NON funziona nemmeno senza l'app ($a)" ;; *) DOT_OK=1; log "controllo: DNS privato fisso funzionante senza l'app (example.org -> $a)" ;; esac
ash "settings put global private_dns_mode opportunistic"
sleep 10
log "sottodomini: m -> $(risolvi $U m.planetwin365.it) | mobile -> $(risolvi $U mobile.planetwin365.it) | www.lottomatica.it -> $(risolvi $U www.lottomatica.it) | www.sisal.it -> $(risolvi $U www.sisal.it) | www.betflag.it -> $(risolvi $U www.betflag.it)"

log "--- Chrome prima del blocco"
ash 'echo "chrome --disable-fre --no-default-browser-check --no-first-run" > /data/local/tmp/chrome-command-line'
ash "am set-debug-app --persistent com.android.chrome" > /dev/null
ash "pm grant com.android.chrome android.permission.POST_NOTIFICATIONS" > /dev/null
apri_chrome "https://www.planetwin365.it/"
sleep 20
foto 00_chrome_prima_del_blocco
if pagina_contiene "ERR_" "be reached"; then
  esito INFO "Chrome: senza blocco il sito non si apre già da questo emulatore ($(testi_schermo))"
else
  dump; esito OK "Chrome: senza blocco la pagina del sito si carica ($(testi_schermo 5))"
fi

# =====================================================================
log "=== 2. Avvio dell'app e blocco dal pulsante"
adb shell am start -W -n $PKG/com.example.sbarramento.MainActivity > /dev/null 2>&1
sleep 6
foto 01_avvio
if dump; then
  cp "$OUT/ui.xml" "$OUT/ui_01_avvio.xml"
  n=$(coord "AVVIA BLOCCO" conta)
  [ "${n:-0}" -ge 2 ] && esito OK "schermata iniziale: $n pulsanti AVVIA BLOCCO" || esito FAIL "schermata iniziale: pulsanti AVVIA BLOCCO trovati: ${n:-0}"
else
  esito FAIL "schermata iniziale non leggibile"
fi
XY_BLOCCO=$(coord "AVVIA BLOCCO" 1)
XY_SVEGLIA=$(coord "ATTIVA SVEGLIA" 0)
XY_IMP=$(coord "Impostazioni" 0)
XY_SITI=$(coord "Siti e sveglie" 0)
log "coordinate: blocco=[$XY_BLOCCO] sveglia=[$XY_SVEGLIA] impostazioni=[$XY_IMP] siti=[$XY_SITI]"

adb shell input tap $XY_BLOCCO
sleep 3
foto 02_richiesta_vpn
if tocca "OK"; then esito OK "richiesta VPN di Android comparsa e accettata"; else esito INFO "richiesta VPN non trovata (vedi foto 02)"; fi
sleep 8
foto 03_blocco_avviato
[ -n "$(app_viva)" ] && esito OK "app ancora aperta dopo AVVIA BLOCCO" || esito FAIL "app chiusa dopo AVVIA BLOCCO"
controlla_errore "avvio blocco"
[ "$(tun_presente)" -ge 1 ] && esito OK "tunnel VPN presente" || esito FAIL "tunnel VPN assente dopo AVVIA BLOCCO"
stato_rete

log "--- nomi con il blocco attivo"
for chi in $U; do
  a=$(risolvi $chi planetwin365.it); b=$(risolvi $chi www.planetwin365.it)
  c=$(risolvi $chi github.com); d=$(risolvi $chi www.google.com)
  log "[$chi] planetwin365.it -> $a | www.planetwin365.it -> $b | github.com -> $c | www.google.com -> $d"
  case "$a$b" in NO*NO*) esito OK "[$chi] il sito bloccato non si risolve" ;; *) esito FAIL "[$chi] il sito bloccato si risolve ancora ($a, $b)" ;; esac
  case "$c" in NO*) esito FAIL "[$chi] github.com NON si risolve con il blocco attivo: $c" ;; *) esito OK "[$chi] i siti non bloccati si risolvono (github.com -> $c)" ;; esac
  case "$d" in NO*) esito FAIL "[$chi] www.google.com NON si risolve con il blocco attivo: $d" ;; *) esito OK "[$chi] www.google.com si risolve ($d)" ;; esac
done
r=$(tcp $U github.com 443); log "TCP github.com:443 -> $r"
case "$r" in rc=0*) esito OK "un sito non bloccato si apre (github.com:443, $r)" ;; *) esito FAIL "un sito non bloccato NON si apre (github.com:443, $r)" ;; esac
IP_APP=$(ip_app)
log "indirizzo del sito trovato dall'app: ${IP_APP:-nessuno}"
if [ -n "$IP_APP" ]; then
  r=$(tcp $U $IP_APP 443); log "TCP $IP_APP:443 (subito dopo l'avvio del blocco) -> $r"
  case "$r" in rc=0*) esito FAIL "appena partito il blocco l'indirizzo del sito è ancora raggiungibile ($r)" ;; *) esito OK "appena partito il blocco l'indirizzo del sito è rifiutato ($r)" ;; esac
else
  esito FAIL "l'app non ha trovato nessun indirizzo per il sito bloccato"
fi

log "--- Chrome con il blocco appena partito (la pagina era già aperta)"
apri_chrome "https://www.planetwin365.it/"
sleep 12
foto 03b_chrome_sito_bloccato
if pagina_contiene "ERR_" "be reached"; then
  esito OK "Chrome: il sito bloccato non si apre ($(testi_schermo 4))"
else
  dump; esito FAIL "Chrome: il sito bloccato si apre ancora ($(testi_schermo 5))"
fi
apri_chrome "https://example.com/"
sleep 10
foto 03c_chrome_altro_sito
if pagina_contiene "Example Domain"; then
  esito OK "Chrome: un sito non bloccato (example.com) si apre"
else
  dump; esito FAIL "Chrome: un sito non bloccato NON si apre ($(testi_schermo 5))"
fi
adb shell am start -W -n $PKG/com.example.sbarramento.MainActivity > /dev/null 2>&1
sleep 3

log "--- schermata Impostazioni / diagnostica"
adb shell input tap $XY_IMP; sleep 2
adb shell input swipe 540 1900 540 500 300; sleep 1
adb shell input swipe 540 1900 540 500 300; sleep 1
foto 04_diagnostica
adb shell input tap $XY_SITI; sleep 2

# =====================================================================
log "=== 2b. App in secondo piano per 45 secondi"
adb shell input keyevent 3
sleep 45
a=$(risolvi $U stackoverflow.com); b=$(risolvi $U www.repubblica.it); c=$(risolvi $U planetwin365.it)
log "in secondo piano: stackoverflow.com -> $a | www.repubblica.it -> $b | planetwin365.it -> $c | tunnel: $(tun_presente)"
case "$a$b" in NO*NO*) esito FAIL "con l'app in secondo piano i siti non bloccati NON si risolvono" ;; *) esito OK "con l'app in secondo piano i siti non bloccati si risolvono" ;; esac
case "$c" in NO*) esito OK "con l'app in secondo piano il sito bloccato resta bloccato" ;; *) esito FAIL "con l'app in secondo piano il sito bloccato si risolve ($c)" ;; esac
r=$(tcp $U stackoverflow.com 443); log "in secondo piano: TCP stackoverflow.com:443 -> $r"
case "$r" in rc=0*) esito OK "con l'app in secondo piano un sito non bloccato si apre" ;; *) esito FAIL "con l'app in secondo piano un sito non bloccato NON si apre ($r)" ;; esac
log "--- avviso sui siti bloccati (Accessibilità)"
SERV=$PKG/com.example.sbarramento.BloccoSitiAccessibilita
ash "settings put secure enabled_accessibility_services $SERV"; ash "settings put secure accessibility_enabled 1"
sleep 4
adb logcat -c
apri_chrome "https://www.planetwin365.it/?avviso"
sleep 10
foto 03e_avviso_sito_bloccato
adb logcat -d -s Sbarramento:I | cut -c19-200 | grep "accessibilit" | tail -6 >> "$LOG"
adb logcat -d -s Sbarramento:I | grep -q "accessibilità: sito bloccato planetwin365.it" && esito OK "Accessibilità: il sito bloccato aperto in Chrome viene riconosciuto" || esito FAIL "Accessibilità: il sito bloccato in Chrome NON viene riconosciuto"
adb logcat -d -s Sbarramento:I | grep -q "accessibilità: avviso mostrato" && esito OK "Accessibilità: compare l'avviso 'Sito bloccato'" || esito FAIL "Accessibilità: l'avviso non compare"
sleep 10
adb logcat -c
apri_chrome "https://example.com/?libero"
sleep 10
foto 03f_sito_libero_con_accessibilita
adb logcat -d -s Sbarramento:I | grep -q "accessibilità: sito bloccato" && esito FAIL "Accessibilità: interviene anche su un sito non bloccato" || esito OK "Accessibilità: su un sito non bloccato non interviene"
ash "settings delete secure enabled_accessibility_services" > /dev/null
adb shell am start -W -n $PKG/com.example.sbarramento.MainActivity > /dev/null 2>&1
sleep 3

log "--- passato il primo minuto e mezzo"
sleep 20
if [ -n "$IP_APP" ]; then
  r=$(tcp $U $IP_APP 443); log "TCP $IP_APP:443 (dopo il primo minuto e mezzo) -> $r"
  case "$r" in rc=0*) esito OK "dopo il primo minuto e mezzo gli indirizzi tornano liberi per gli altri siti che li usano" ;; *) esito INFO "dopo il primo minuto e mezzo l'indirizzo è ancora rifiutato ($r)" ;; esac
fi
apri_chrome "https://www.planetwin365.it/?dopo"
sleep 12
foto 03d_chrome_sito_bloccato_dopo
if pagina_contiene "ERR_" "be reached"; then
  esito OK "Chrome: dopo il primo minuto e mezzo il sito resta bloccato ($(testi_schermo 4))"
else
  dump; esito FAIL "Chrome: dopo il primo minuto e mezzo il sito si apre ($(testi_schermo 5))"
fi
adb shell am start -W -n $PKG/com.example.sbarramento.MainActivity > /dev/null 2>&1
sleep 3

log "=== 3. DNS privato di Android impostato su un provider (controllo senza app: DOT_OK=$DOT_OK)"
prova_dns_privato() { # provider nome1 nome2
  ash "settings put global private_dns_specifier $1"; ash "settings put global private_dns_mode hostname"
  sleep 20
  local a b c r
  a=$(risolvi $U $2); b=$(risolvi $U $3); c=$(risolvi $U www.planetwin365.it)
  log "[$1] $2 -> $a | $3 -> $b | www.planetwin365.it -> $c | tunnel: $(tun_presente)"
  case "$a$b" in NO*NO*) esito FAIL "con DNS privato $1 + blocco attivo NESSUN sito si risolve" ;; *) esito OK "con DNS privato $1 i siti non bloccati si risolvono" ;; esac
  r=$(tcp $U $2 443); log "[$1] TCP $2:443 -> $r"
  case "$r" in rc=0*) esito OK "con DNS privato $1 un sito non bloccato si apre" ;; *) esito FAIL "con DNS privato $1 un sito non bloccato NON si apre ($r)" ;; esac
  case "$c" in NO*) esito OK "con DNS privato $1 il sito bloccato non si risolve" ;; *)
    r=$(tcp $U $c 443); log "[$1] TCP $c:443 (sito bloccato) -> $r"
    case "$r" in rc=0*) esito INFO "limite noto: con DNS privato $1 il sito bloccato resta raggiungibile a un indirizzo non ancora visto ($c)" ;; *) esito OK "con DNS privato $1 il sito bloccato è rifiutato all'indirizzo ($c, $r)" ;; esac ;;
  esac
  ash "dumpsys connectivity" | grep -E "ni\{(WIFI|VPN)" | sed 's/.*lp{{/lp{{/' | cut -c1-420 >> "$LOG"
}
prova_dns_privato dns.google mozilla.org debian.org
adb shell input tap $XY_IMP; sleep 2
adb shell input swipe 540 1900 540 500 300; sleep 1
adb shell input swipe 540 1900 540 500 300; sleep 1
foto 04b_diagnostica_dns_privato
adb shell input tap $XY_SITI; sleep 2
foto 04c_avviso_dns_privato
prova_dns_privato one.one.one.one python.org kernel.org
ash "settings put global private_dns_mode opportunistic"
sleep 15
a=$(risolvi $U ubuntu.com); c=$(risolvi $U planetwin365.it)
log "[automatico] ubuntu.com -> $a | planetwin365.it -> $c"
case "$a" in NO*) esito FAIL "tornando a DNS privato automatico i siti non si risolvono" ;; *) esito OK "tornando a DNS privato automatico i siti si risolvono" ;; esac
case "$c" in NO*) esito OK "tornando a DNS privato automatico il sito bloccato non si risolve" ;; *) esito FAIL "tornando a DNS privato automatico il sito bloccato si risolve ($c)" ;; esac

# =====================================================================
log "=== 4. Sveglia dal pulsante"
adb shell input tap $XY_SVEGLIA
sleep 3
foto 05_sveglia_attiva
[ -n "$(app_viva)" ] && esito OK "app ancora aperta dopo ATTIVA SVEGLIA" || esito FAIL "app chiusa dopo ATTIVA SVEGLIA"
controlla_errore "attiva sveglia"
ash "dumpsys alarm" | grep -B2 -A7 "$PKG" | head -60 >> "$LOG"
n=$(ash "dumpsys alarm" | grep -c "$PKG")
[ "$n" -ge 1 ] && esito OK "allarmi programmati presso Android (righe: $n)" || esito FAIL "nessun allarme programmato"
adb shell input tap $XY_SVEGLIA
sleep 2

# =====================================================================
log "=== 5. Il blocco non si può annullare"
adb shell input tap $XY_BLOCCO
sleep 2
foto 06_tocco_blocco_attivo
if pagina_contiene "Annulla blocco" "Annullare il blocco?"; then
  esito FAIL "toccando BLOCCO ATTIVO compare ancora la richiesta di annullamento"
  adb shell input keyevent 4
else
  esito OK "toccando BLOCCO ATTIVO non compare nessuna richiesta di annullamento"
fi
sleep 3
[ "$(tun_presente)" -ge 1 ] && esito OK "dopo il tocco il blocco resta attivo (tunnel VPN presente)" || esito FAIL "dopo il tocco il tunnel VPN non c'è più"
a=$(risolvi $U planetwin365.it)
case "$a" in NO*) esito OK "dopo il tocco il sito resta bloccato" ;; *) esito FAIL "dopo il tocco il sito si risolve ($a)" ;; esac
adb shell input tap $XY_IMP; sleep 2
foto 07_impostazioni_blocco
if pagina_contiene "Consenti di annullare un blocco"; then esito FAIL "nelle Impostazioni c'è ancora l'interruttore per annullare"; else esito OK "nelle Impostazioni non c'è più l'interruttore per annullare"; fi
adb shell input tap $XY_SITI; sleep 2
salva_logcat A

# =====================================================================
log "=== 6. Riavvio del telefono con blocco e sveglia attivi"
ADESSO=$(ash "date +%s")
FINE=$(( (ADESSO + 480) * 1000 ))
scrivi_prefs '[{"id":1,"nomeSito":"Planetwin365","nota":"Nota di prova","domini":["planetwin365.it"],"app":[],"durataMinuti":8,"bloccoAttivo":true,"fineBloccoMs":'"$FINE"',"svegliaAttiva":true,"intervalloSvegliaMin":1,"prossimaSvegliaMs":0},{"id":2,"nomeSito":"Sisal","nota":"","domini":["sisal.it"],"app":[],"durataMinuti":60,"bloccoAttivo":false,"fineBloccoMs":0,"svegliaAttiva":false,"intervalloSvegliaMin":15,"prossimaSvegliaMs":0}]'
adb shell am start -W -n $PKG/com.example.sbarramento.MainActivity > /dev/null 2>&1
sleep 8
foto 08_prima_del_riavvio
[ "$(tun_presente)" -ge 1 ] && esito OK "aprendo l'app con un blocco in corso il filtro si accende" || esito FAIL "aprendo l'app con un blocco in corso il filtro NON si accende"
controlla_errore "apertura con blocco in corso"
log "riavvio..."
adb reboot
sleep 10
adb wait-for-device
for i in $(seq 1 150); do
  [ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = "1" ] && break
  sleep 2
done
diventa_root
adb logcat -G 16M > /dev/null 2>&1
ash "input keyevent 82" > /dev/null
ash "wm dismiss-keyguard" > /dev/null
log "telefono riavviato; attendo che Android consegni all'app l'avviso di avvio (fino a 150 s)"
for i in $(seq 1 30); do
  [ "$(ash "dumpsys alarm" | grep -c "$PKG")" -ge 1 ] && break
  sleep 5
done
log "attesa terminata dopo $(( i * 5 )) s"
sleep 12
foto 09_dopo_riavvio
ash "dumpsys alarm" | grep -B2 -A7 "$PKG" | head -60 >> "$LOG"
n=$(ash "dumpsys alarm" | grep -c "$PKG")
[ "$n" -ge 1 ] && esito OK "dopo il riavvio gli allarmi sono riprogrammati (righe: $n)" || esito FAIL "dopo il riavvio nessun allarme riprogrammato"
[ -n "$(app_viva)" ] && log "processo dell'app attivo dopo il riavvio" || log "processo dell'app NON attivo dopo il riavvio"
if [ "$(tun_presente)" -ge 1 ]; then
  esito OK "dopo il riavvio il filtro riparte da solo"
else
  esito FAIL "dopo il riavvio il filtro NON riparte da solo (i siti restano aperti finché non si apre l'app)"
fi
a=$(risolvi $U planetwin365.it); c=$(risolvi $U github.com)
log "dopo il riavvio: planetwin365.it -> $a | github.com -> $c"
case "$a" in NO*) esito OK "dopo il riavvio il sito bloccato non si risolve" ;; *) esito FAIL "dopo il riavvio il sito bloccato si risolve ($a)" ;; esac
case "$c" in NO*) esito FAIL "dopo il riavvio i siti non bloccati NON si risolvono" ;; *) esito OK "dopo il riavvio i siti non bloccati si risolvono" ;; esac
stato_rete

log "attendo la sveglia (intervallo 1 minuto)..."
ok=0
for i in $(seq 1 30); do
  if notifiche | grep -q "Sveglia"; then ok=1; break; fi
  sleep 5
done
notifiche >> "$LOG"
[ "$ok" = 1 ] && esito OK "la sveglia suona dopo il riavvio (notifica con la nota)" || esito FAIL "la sveglia non ha suonato entro 150 s dal riavvio"
notifiche | grep -q "Nota di prova" && esito OK "la notifica della sveglia riporta la nota" || esito INFO "nota non trovata nella notifica"
foto 10_sveglia

log "attendo la fine del blocco..."
for i in $(seq 1 120); do
  [ "$(ash "date +%s")" -ge $(( FINE / 1000 + 20 )) ] && break
  sleep 5
done
sleep 10
notifiche >> "$LOG"
notifiche | grep -q "Blocco terminato" && esito OK "a fine blocco arriva la notifica 'Blocco terminato'" || esito FAIL "nessuna notifica di fine blocco"
[ "$(tun_presente)" -eq 0 ] && esito OK "a fine blocco il tunnel VPN si chiude" || esito FAIL "a fine blocco il tunnel VPN resta acceso"
a=$(risolvi $U planetwin365.it)
case "$a" in NO*) esito FAIL "a fine blocco il sito resta irraggiungibile ($a)" ;; *) esito OK "a fine blocco il sito torna raggiungibile ($a)" ;; esac
foto 11_fine_blocco
controlla_errore "riavvio, sveglia e fine blocco"
salva_logcat B

# =====================================================================
log "=== 7. Blocco di un'app"
BERSAGLIO=""
for p in com.google.android.deskclock com.google.android.calculator com.google.android.contacts com.google.android.apps.photos com.android.chrome; do
  if ash "pm list packages $p" | grep -q "^package:$p$"; then BERSAGLIO=$p; break; fi
done
log "app da bloccare nella prova: $BERSAGLIO"
ADESSO=$(ash "date +%s")
FINE=$(( (ADESSO + 900) * 1000 ))
scrivi_prefs '[{"id":1,"nomeSito":"App di prova","nota":"","domini":[],"app":["'"$BERSAGLIO"'"],"durataMinuti":15,"bloccoAttivo":true,"fineBloccoMs":'"$FINE"',"svegliaAttiva":false,"intervalloSvegliaMin":15,"prossimaSvegliaMs":0}]'
ash "pm grant $BERSAGLIO android.permission.POST_NOTIFICATIONS" > /dev/null
ash "appops set $PKG GET_USAGE_STATS allow"
ash "appops set $PKG SYSTEM_ALERT_WINDOW allow"
adb shell am start -W -n $PKG/com.example.sbarramento.MainActivity > /dev/null 2>&1
sleep 6
foto 12_blocco_app_avviato
adb shell input keyevent 3
sleep 3
adb shell monkey -p $BERSAGLIO -c android.intent.category.LAUNCHER 1 > /dev/null 2>&1
sleep 6
foto 13_app_bloccata
ash "dumpsys activity activities" | grep -E "topResumedActivity|mFocusedApp" | head -3 >> "$LOG"
if dump && coord "App bloccata" 0 > /dev/null; then
  esito OK "aprendo un'app bloccata compare l'avviso 'App bloccata'"
  if ash "dumpsys activity activities" | grep -E "topResumedActivity" | grep -qi "launcher"; then
    esito OK "l'app bloccata viene chiusa e si torna alla Home"
  else
    esito FAIL "l'app bloccata resta aperta sotto l'avviso"
  fi
  tocca "Ho capito"
  sleep 3
  foto 14_dopo_ho_capito
  if dump && coord "App bloccata" 0 > /dev/null; then esito FAIL "'Ho capito' non toglie l'avviso"; else esito OK "'Ho capito' toglie l'avviso"; fi
  adb shell monkey -p $BERSAGLIO -c android.intent.category.LAUNCHER 1 > /dev/null 2>&1
  sleep 6
  if dump && coord "App bloccata" 0 > /dev/null; then esito OK "riaprendo l'app bloccata l'avviso ricompare"; else esito FAIL "riaprendo l'app bloccata l'avviso non ricompare"; fi
  foto 15_app_bloccata_di_nuovo
else
  esito FAIL "aprendo un'app bloccata NON compare l'avviso 'App bloccata'"
fi
controlla_errore "blocco app"
salva_logcat C
adb shell am force-stop $PKG

log "=== Fine"
cat "$ESITI"
exit 0
