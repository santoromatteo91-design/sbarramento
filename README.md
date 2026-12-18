# Sbarramento

App Android (Kotlin, Jetpack Compose) che blocca per un tempo fisso siti web e app, con una sveglia periodica indipendente per ogni sito.

## Come si ottiene l'app sul telefono

1. Ogni modifica al codice su `main` avvia la build (scheda **Actions**).
2. Quando finisce, l'APK è nella pagina **Releases** (`Sbarramento.apk`).
3. Dal telefono: apri la release più recente, scarica `Sbarramento.apk` e installalo.
   Le build nuove si installano sopra la versione precedente: la chiave di firma è sempre la stessa (`sbarramento.keystore`).
4. Se Android rifiuta il file con un generico "App non installata", installa `Installatore.apk`
   (stessa pagina) e usalo per installare `Sbarramento.apk`: mostra il motivo esatto del rifiuto.

## Struttura

- `app/src/main/java/com/example/sbarramento/` codice dell'app
  - `MainActivity.kt` stato, barra in basso e logica dei blocchi
  - `SchermataSiti.kt`, `SchermataImpostazioni.kt` schermate
  - `Aspetto.kt`, `Icone.kt` colori e icone
  - `BloccoVpnService.kt` blocco dei siti: VPN locale che filtra i nomi dei siti (DNS) e rifiuta gli indirizzi dei siti bloccati
  - `DnsPacket.kt`, `Domini.kt` lettura e costruzione dei pacchetti di rete
  - `BloccoAppService.kt` blocco delle app
  - `Allarmi.kt` fine blocco e sveglie ogni N minuti
  - `Storage.kt` dati salvati sul telefono
  - `App.kt` registro dell'ultimo errore
- `.github/workflows/apk.yml` build automatica dell'APK (ramo `main`)
- `.github/workflows/prova.yml` + `prove/` prova automatica su un telefono Android virtuale

Nome tecnico dell'app: `io.github.santoromatteo91.sbarramento` (fino alla build 10 era `com.example.sbarramento`).

## Prova automatica

Un push sul ramo `prova` avvia un emulatore Android, installa l'app e controlla davvero:
avvio di un blocco dal pulsante, sito bloccato irraggiungibile e altri siti raggiungibili,
DNS privato di Android, sveglie, blocco non annullabile, riavvio del telefono, fine del blocco e blocco di un'app.
La prova gira su Android 15 e Android 16. I risultati (esiti, registro e schermate) finiscono nei rami `prova-risultati-35` e `prova-risultati-36`.
