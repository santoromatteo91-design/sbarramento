package com.example.sbarramento

import android.app.AppOpsManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Process
import android.provider.Settings
import androidx.core.content.ContextCompat

/** Coordina i due sistemi di blocco: VPN locale per i siti web e controllo in primo piano per le app. */
object Blocchi {

    /** Accende o spegne i servizi in base ai blocchi attualmente in corso. */
    fun sincronizza(context: Context) {
        val adesso = System.currentTimeMillis()
        val attivi = Storage.carica(context).filter { it.bloccoInCorso(adesso) }
        val serveVpn = attivi.any { it.domini.isNotEmpty() }
        val serveApp = attivi.any { it.app.isNotEmpty() }

        val vpn = Intent(context, BloccoVpnService::class.java)
        val app = Intent(context, BloccoAppService::class.java)
        Registro.i("sincronizza serveVpn=$serveVpn serveApp=$serveApp")
        try {
            if (serveVpn) {
                ContextCompat.startForegroundService(context, vpn)
            } else {
                BloccoVpnService.fermaSeAttivo()
                context.stopService(vpn)
            }
        } catch (e: Exception) {
            Registro.i("sincronizza: avvio VPN fallito: $e")
            // Avvio non consentito in background (per esempio subito dopo il riavvio): si riprova all'apertura dell'app.
            StatoVpn.errore = "avvio servizio: ${e.javaClass.simpleName}"
        }
        try {
            if (serveApp) ContextCompat.startForegroundService(context, app) else context.stopService(app)
        } catch (e: Exception) {
            Registro.i("sincronizza: avvio blocco app fallito: $e")
        }
    }

    /** App con una schermata di avvio (quelle che l'utente vede nel menu), ordinate per nome. */
    fun appInstallate(context: Context): List<Pair<String, String>> {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return pm.queryIntentActivities(intent, 0)
            .map { Pair(it.loadLabel(pm).toString(), it.activityInfo.packageName) }
            .filter { it.second != context.packageName }
            .distinctBy { it.second }
            .sortedBy { it.first.lowercase() }
    }

    fun nomeApp(context: Context, pacchetto: String): String =
        try {
            val pm = context.packageManager
            pm.getApplicationLabel(pm.getApplicationInfo(pacchetto, 0)).toString()
        } catch (e: Exception) {
            pacchetto
        }

    fun accessoUtilizzoConcesso(context: Context): Boolean {
        val ops = context.getSystemService(AppOpsManager::class.java)
        val modo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ops.unsafeCheckOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName
            )
        } else {
            @Suppress("DEPRECATION")
            ops.checkOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName
            )
        }
        return modo == AppOpsManager.MODE_ALLOWED
    }

    fun sovrapposizioneConcessa(context: Context): Boolean = Settings.canDrawOverlays(context)

    fun apriImpostazioniUtilizzo(context: Context) {
        context.startActivity(
            Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }

    /** Apre le impostazioni di rete di Android (da lì si arriva al "DNS privato"). */
    fun apriImpostazioniRete(context: Context) {
        for (azione in listOf(Settings.ACTION_WIRELESS_SETTINGS, Settings.ACTION_SETTINGS)) {
            try {
                context.startActivity(Intent(azione).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return
            } catch (e: Exception) {
            }
        }
    }

    fun apriImpostazioniSovrapposizione(context: Context) {
        context.startActivity(
            Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }
}
