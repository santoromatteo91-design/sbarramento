package com.example.sbarramento

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

object Allarmi {
    const val CANALE = "sbarramento_allarmi"
    const val EXTRA_ID = "modulo_id"
    const val EXTRA_TIPO = "tipo"
    const val TIPO_BLOCCO = "blocco"      // fine del blocco di un sito
    const val TIPO_SVEGLIA = "sveglia"    // sveglia periodica del sito (ogni N minuti)

    fun creaCanale(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val suono = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
        val attributi = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        val canale = NotificationChannel(
            CANALE,
            "Sveglie e fine blocco",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Sveglie dei siti e avviso di fine blocco"
            setSound(suono, attributi)
            enableVibration(true)
        }
        context.getSystemService(NotificationManager::class.java)
            .createNotificationChannel(canale)
    }

    private fun codice(id: Int, tipo: String): Int =
        id * 10 + if (tipo == TIPO_BLOCCO) 1 else 2

    private fun intentAllarme(context: Context, id: Int, tipo: String): PendingIntent {
        val intent = Intent(context, AllarmeReceiver::class.java)
            .putExtra(EXTRA_ID, id)
            .putExtra(EXTRA_TIPO, tipo)
        return PendingIntent.getBroadcast(
            context,
            codice(id, tipo),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    /** Programma un allarme preciso, anche con telefono bloccato o in risparmio energetico. */
    fun programma(context: Context, id: Int, tipo: String, quandoMs: Long) {
        val manager = context.getSystemService(AlarmManager::class.java)
        val apriApp = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE
        )
        val pending = intentAllarme(context, id, tipo)
        try {
            manager.setAlarmClock(AlarmManager.AlarmClockInfo(quandoMs, apriApp), pending)
        } catch (e: SecurityException) {
            Registro.i("allarme preciso negato: $e")
            // Permesso per gli allarmi precisi non concesso: si usa un allarme normale
            // (può suonare con qualche minuto di ritardo) invece di far chiudere l'app.
            try {
                manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, quandoMs, pending)
            } catch (e2: Exception) {
            }
        }
    }

    fun annulla(context: Context, id: Int, tipo: String) {
        val manager = context.getSystemService(AlarmManager::class.java)
        val pending = intentAllarme(context, id, tipo)
        manager.cancel(pending)
        pending.cancel()
    }

    /**
     * Accende la sveglia del sito: suonerà tra "intervalloSvegliaMin" minuti e poi si ripete.
     * Restituisce il modulo aggiornato (da salvare) con l'orario della prossima suoneria.
     */
    fun avviaSveglia(context: Context, modulo: ModuloSito): ModuloSito {
        val quando = System.currentTimeMillis() + modulo.intervalloSvegliaMin * 60_000L
        programma(context, modulo.id, TIPO_SVEGLIA, quando)
        return modulo.copy(svegliaAttiva = true, prossimaSvegliaMs = quando)
    }

    fun mostraNotifica(context: Context, id: Int, tipo: String, titolo: String, testo: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        creaCanale(context)

        val apriApp = PendingIntent.getActivity(
            context,
            id,
            Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val notifica = NotificationCompat.Builder(context, CANALE)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle(titolo)
            .setContentText(testo)
            .setStyle(NotificationCompat.BigTextStyle().bigText(testo))
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM))
            .setVibrate(longArrayOf(0, 500, 300, 500))
            .setContentIntent(apriApp)
            .setAutoCancel(true)
            .build()

        NotificationManagerCompat.from(context).notify(codice(id, tipo), notifica)
    }
}

class AllarmeReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        Registro.i("ricevitore: azione=${intent.action} id=${intent.getIntExtra(Allarmi.EXTRA_ID, -1)} tipo=${intent.getStringExtra(Allarmi.EXTRA_TIPO)}")
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) {
            ripristinaDopoRiavvio(context)
            return
        }

        val id = intent.getIntExtra(Allarmi.EXTRA_ID, -1)
        val tipo = intent.getStringExtra(Allarmi.EXTRA_TIPO) ?: return
        val moduli = Storage.carica(context)
        val modulo = moduli.firstOrNull { it.id == id } ?: return
        val nome = modulo.nome()

        if (tipo == Allarmi.TIPO_BLOCCO) {
            val adesso = System.currentTimeMillis()
            // Ignora un allarme vecchio se nel frattempo il blocco è stato annullato o riavviato.
            // (Se l'app aperta ha già chiuso il blocco, l'avviso di fine va mandato lo stesso.)
            if (modulo.fineBloccoMs > adesso + 5000) return
            Storage.salva(
                context,
                moduli.map { if (it.id == id) it.copy(bloccoAttivo = false) else it }
            )
            Blocchi.sincronizza(context)
            Allarmi.mostraNotifica(context, id, tipo, "Blocco terminato", "$nome è di nuovo accessibile")
        } else {
            if (!modulo.svegliaAttiva) return
            // La sveglia si ripete ogni N minuti finché resta attiva.
            val prossima = System.currentTimeMillis() + modulo.intervalloSvegliaMin * 60_000L
            Allarmi.programma(context, id, Allarmi.TIPO_SVEGLIA, prossima)
            Storage.salva(
                context,
                moduli.map { if (it.id == id) it.copy(prossimaSvegliaMs = prossima) else it }
            )
            val testo = if (modulo.nota.isBlank()) "Promemoria per $nome" else modulo.nota
            Allarmi.mostraNotifica(context, id, tipo, "Sveglia · $nome", testo)
        }
    }

    /** Gli allarmi si perdono al riavvio del telefono: li riprogramma. */
    private fun ripristinaDopoRiavvio(context: Context) {
        val adesso = System.currentTimeMillis()
        val aggiornati = Storage.carica(context).map { originale ->
            // La sveglia riparte contando da adesso.
            val m = if (originale.svegliaAttiva) Allarmi.avviaSveglia(context, originale) else originale
            if (m.bloccoAttivo) {
                if (m.fineBloccoMs > adesso) {
                    Allarmi.programma(context, m.id, Allarmi.TIPO_BLOCCO, m.fineBloccoMs)
                    m
                } else {
                    m.copy(bloccoAttivo = false)
                }
            } else {
                m
            }
        }
        Storage.salva(context, aggiornati)
        Blocchi.sincronizza(context)
    }
}
