# Sbarramento

App Android (Kotlin, Jetpack Compose) che blocca per un tempo fisso siti web e app, con una sveglia periodica indipendente per ogni sito.

## Come si ottiene l'app sul telefono

1. Ogni modifica al codice su `main` avvia la build (scheda **Actions**).
2. Quando finisce, l'APK è nella pagina **Releases** (`Sbarramento.apk`).
3. Dal telefono: apri la release più recente, scarica `Sbarramento.apk` e installalo.
   Le build nuove si installano sopra la versione precedente: la chiave di firma è sempre la stessa.

## Struttura

- `app/src/main/java/com/example/sbarramento/` codice dell'app
  - `MainActivity.kt` stato, barra in basso e logica dei blocchi
  - `SchermataSiti.kt`, `SchermataImpostazioni.kt` schermate
  - `Aspetto.kt`, `Icone.kt` colori e icone
  - `BloccoVpnService.kt` blocco dei siti (VPN locale che filtra solo le richieste DNS)
  - `BloccoAppService.kt` blocco delle app
  - `Allarmi.kt` fine blocco e sveglie ogni N minuti
  - `Storage.kt` dati salvati sul telefono
- `.github/workflows/apk.yml` build automatica

`debug.keystore` è la chiave di firma di prova, usata solo per installare l'app a mano.
