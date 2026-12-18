package com.example.sbarramento.installatore;

import android.app.Activity;
import android.app.PendingIntent;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.StatFs;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.InputStream;
import java.io.OutputStream;
import java.security.MessageDigest;

/**
 * Installa un file APK scelto dall'utente con il sistema di installazione di Android
 * e mostra sullo schermo l'esito esatto, compreso il motivo di un eventuale rifiuto.
 */
public class MainActivity extends Activity {

    private static final String AZIONE_ESITO = "io.github.santoromatteo91.sbarramento.installatore.ESITO";
    private static final int SCEGLI_FILE = 1;
    private static final String SBARRAMENTO = "io.github.santoromatteo91.sbarramento";

    private TextView stato;
    private TextView dettagli;
    private Button pulsantePermesso;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        int m = dp(20);

        TextView titolo = new TextView(this);
        titolo.setText("Installatore Sbarramento");
        titolo.setTextSize(24);
        titolo.setTypeface(Typeface.DEFAULT_BOLD);
        titolo.setTextColor(Color.WHITE);

        TextView spiegazione = new TextView(this);
        spiegazione.setText("Scegli il file Sbarramento.apk che hai scaricato (di solito nella cartella Download). "
                + "Se Android lo rifiuta, qui sotto compare il motivo esatto: fai uno screenshot e mandalo.");
        spiegazione.setTextSize(15);
        spiegazione.setTextColor(0xFFB8C2D9);
        spiegazione.setPadding(0, dp(8), 0, dp(16));

        pulsantePermesso = new Button(this);
        pulsantePermesso.setText("1. Consenti di installare app");
        pulsantePermesso.setOnClickListener(v -> apriPermesso());

        Button scegli = new Button(this);
        scegli.setText("Scegli il file APK e installa");
        scegli.setOnClickListener(v -> scegliFile());

        stato = new TextView(this);
        stato.setTextSize(20);
        stato.setTypeface(Typeface.DEFAULT_BOLD);
        stato.setTextColor(Color.WHITE);
        stato.setPadding(0, dp(20), 0, dp(8));

        dettagli = new TextView(this);
        dettagli.setTextSize(13);
        dettagli.setTextColor(0xFFF4B740);
        dettagli.setTextIsSelectable(true);

        LinearLayout colonna = new LinearLayout(this);
        colonna.setOrientation(LinearLayout.VERTICAL);
        colonna.setPadding(m, dp(48), m, m);
        colonna.addView(titolo);
        colonna.addView(spiegazione);
        colonna.addView(pulsantePermesso);
        colonna.addView(scegli);
        colonna.addView(stato);
        colonna.addView(dettagli);

        ScrollView scorri = new ScrollView(this);
        scorri.setBackgroundColor(0xFF0B1328);
        scorri.addView(colonna);
        setContentView(scorri);

        mostraInfoTelefono();
        gestisci(getIntent());
    }

    @Override
    protected void onResume() {
        super.onResume();
        boolean permesso = Build.VERSION.SDK_INT < Build.VERSION_CODES.O
                || getPackageManager().canRequestPackageInstalls();
        pulsantePermesso.setVisibility(permesso ? View.GONE : View.VISIBLE);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        gestisci(intent);
    }

    /** Arriva un file aperto con l'Installatore, oppure l'esito di un'installazione. */
    private void gestisci(Intent intent) {
        if (intent == null) return;
        if (AZIONE_ESITO.equals(intent.getAction())) {
            esito(intent);
        } else if (intent.getStringExtra("file_interno") != null) {
            // Solo per la prova automatica: un file già copiato nella cartella privata dell'app.
            java.io.File f = new java.io.File(getFilesDir(), new java.io.File(intent.getStringExtra("file_interno")).getName());
            if (f.exists()) installa(Uri.fromFile(f));
        } else if (Intent.ACTION_VIEW.equals(intent.getAction()) && intent.getData() != null) {
            installa(intent.getData());
        }
    }

    private void apriPermesso() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + getPackageName())));
        }
    }

    private void scegliFile() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        intent.putExtra(Intent.EXTRA_MIME_TYPES,
                new String[]{"application/vnd.android.package-archive", "application/octet-stream"});
        startActivityForResult(intent, SCEGLI_FILE);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == SCEGLI_FILE && resultCode == RESULT_OK && data != null && data.getData() != null) {
            installa(data.getData());
        }
    }

    private void installa(Uri file) {
        stato.setText("Installazione in corso…");
        stato.setTextColor(Color.WHITE);
        mostraInfoTelefono();
        new Thread(() -> {
            String errore = null;
            try {
                PackageInstaller installer = getPackageManager().getPackageInstaller();
                PackageInstaller.SessionParams parametri =
                        new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    parametri.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_REQUIRED);
                }
                int id = installer.createSession(parametri);
                long byte_ = 0;
                MessageDigest sha = MessageDigest.getInstance("SHA-256");
                try (PackageInstaller.Session sessione = installer.openSession(id)) {
                    try (InputStream in = getContentResolver().openInputStream(file);
                         OutputStream out = sessione.openWrite("Sbarramento.apk", 0, -1)) {
                        byte[] buffer = new byte[65536];
                        int n;
                        while ((n = in.read(buffer)) > 0) {
                            out.write(buffer, 0, n);
                            sha.update(buffer, 0, n);
                            byte_ += n;
                        }
                        sessione.fsync(out);
                    }
                    final String info = "File: " + byte_ + " byte, SHA-256 " + esadecimale(sha.digest()).substring(0, 16);
                    runOnUiThread(() -> dettagli.append("\n" + info));

                    Intent ritorno = new Intent(this, MainActivity.class).setAction(AZIONE_ESITO);
                    int flag = PendingIntent.FLAG_UPDATE_CURRENT;
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) flag |= PendingIntent.FLAG_MUTABLE;
                    PendingIntent pi = PendingIntent.getActivity(this, id, ritorno, flag);
                    sessione.commit(pi.getIntentSender());
                }
            } catch (Throwable e) {
                errore = e.getClass().getSimpleName() + ": " + e.getMessage();
            }
            if (errore != null) {
                final String testo = errore;
                runOnUiThread(() -> {
                    stato.setText("Errore prima dell'installazione");
                    stato.setTextColor(0xFFFF6B6B);
                    dettagli.append("\n" + testo);
                });
            }
        }).start();
    }

    private void esito(Intent intent) {
        int codice = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, -999);
        String messaggio = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
        if (codice == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            Intent conferma = intent.getParcelableExtra(Intent.EXTRA_INTENT);
            if (conferma != null) {
                stato.setText("Conferma l'installazione…");
                startActivity(conferma);
            }
            return;
        }
        if (codice == PackageInstaller.STATUS_SUCCESS) {
            stato.setText("Installata correttamente");
            stato.setTextColor(0xFF3CD3C4);
        } else {
            stato.setText("Android ha rifiutato l'installazione");
            stato.setTextColor(0xFFFF6B6B);
        }
        dettagli.append("\n\nEsito: " + nomeEsito(codice) + " (" + codice + ")"
                + "\nMotivo: " + (messaggio == null ? "nessun dettaglio" : messaggio));
        String altro = intent.getStringExtra(PackageInstaller.EXTRA_OTHER_PACKAGE_NAME);
        if (altro != null) dettagli.append("\nIn conflitto con: " + altro);
        int giaPresente = intent.getIntExtra("android.content.pm.extra.LEGACY_STATUS", 0);
        if (giaPresente != 0) dettagli.append("\nCodice interno: " + giaPresente);
        dettagli.append("\n" + infoSbarramento());
    }

    private void mostraInfoTelefono() {
        StatFs spazio = new StatFs(Environment.getDataDirectory().getPath());
        long liberiMb = spazio.getAvailableBytes() / (1024 * 1024);
        dettagli.setText("Telefono: " + Build.MANUFACTURER + " " + Build.MODEL
                + "\nAndroid " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")"
                + (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M ? ", patch " + Build.VERSION.SECURITY_PATCH : "")
                + "\nSpazio libero: " + liberiMb + " MB"
                + "\n" + infoSbarramento());
    }

    private String infoSbarramento() {
        try {
            PackageInfo info = getPackageManager().getPackageInfo(SBARRAMENTO, 0);
            long versione = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P ? info.getLongVersionCode() : info.versionCode;
            return "Sbarramento installata: versione " + versione;
        } catch (PackageManager.NameNotFoundException e) {
            return "Sbarramento non installata";
        }
    }

    private static String nomeEsito(int codice) {
        switch (codice) {
            case PackageInstaller.STATUS_SUCCESS: return "RIUSCITA";
            case PackageInstaller.STATUS_FAILURE: return "FALLITA";
            case PackageInstaller.STATUS_FAILURE_BLOCKED: return "BLOCCATA";
            case PackageInstaller.STATUS_FAILURE_ABORTED: return "ANNULLATA";
            case PackageInstaller.STATUS_FAILURE_INVALID: return "FILE NON VALIDO";
            case PackageInstaller.STATUS_FAILURE_CONFLICT: return "CONFLITTO";
            case PackageInstaller.STATUS_FAILURE_STORAGE: return "SPAZIO";
            case PackageInstaller.STATUS_FAILURE_INCOMPATIBLE: return "INCOMPATIBILE";
            default: return "SCONOSCIUTO";
        }
    }

    private static String esadecimale(byte[] dati) {
        StringBuilder sb = new StringBuilder();
        for (byte b : dati) sb.append(String.format("%02x", b));
        return sb.toString();
    }

    private int dp(int valore) {
        return Math.round(valore * getResources().getDisplayMetrics().density);
    }
}
