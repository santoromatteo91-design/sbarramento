package com.example.sbarramento

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Tiene d'occhio quale app è in primo piano. Se è una app bloccata copre lo schermo con
 * l'avviso "App bloccata" e riporta alla schermata Home.
 * Servono "Accesso all'utilizzo" e "Mostra sopra altre app".
 */
class BloccoAppService : Service() {

    private val handler = Handler(Looper.getMainLooper())
    private var thread: Thread? = null
    private var copertura: View? = null          // solo sul thread principale

    @Volatile private var attivo = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        avviaInPrimoPiano()
        if (!attivo) {
            attivo = true
            thread = Thread({ ciclo() }, "sbarramento-app").also { it.start() }
        }
        return START_STICKY
    }

    private fun avviaInPrimoPiano() {
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(CANALE, "Blocco attivo", NotificationManager.IMPORTANCE_LOW)
            )
        }
        val apriApp = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CANALE)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        val notifica = builder
            .setSmallIcon(android.R.drawable.ic_lock_lock)
            .setContentTitle("Sbarramento")
            .setContentText("Blocco delle app in corso")
            .setContentIntent(apriApp)
            .setOngoing(true)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(ID_NOTIFICA, notifica, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(ID_NOTIFICA, notifica)
        }
    }

    private fun ciclo() {
        val usage = getSystemService(UsageStatsManager::class.java)
        // All'avvio guarda indietro di 12 ore per scoprire quale app è già aperta in questo momento.
        var daControllare = System.currentTimeMillis() - 12 * 60 * 60 * 1000L
        var inPrimoPiano: String? = null
        var schermataInPrimoPiano: String? = null
        var ultimaVista: String? = null
        val evento = UsageEvents.Event()

        while (attivo) {
            try {
                val adesso = System.currentTimeMillis()
                val eventi = usage.queryEvents(daControllare, adesso)
                while (eventi.hasNextEvent()) {
                    eventi.getNextEvent(evento)
                    val pacchetto = evento.packageName
                    if (evento.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND) {
                        inPrimoPiano = pacchetto
                        schermataInPrimoPiano = evento.className
                    } else if (evento.eventType == UsageEvents.Event.MOVE_TO_BACKGROUND) {
                        // Si azzera solo se a chiudersi è proprio la schermata in primo piano:
                        // passando da una schermata all'altra della stessa app l'ordine degli eventi può invertirsi.
                        if (pacchetto == inPrimoPiano && evento.className == schermataInPrimoPiano) {
                            inPrimoPiano = null
                            schermataInPrimoPiano = null
                        }
                    }
                }
                daControllare = adesso - 1000L   // piccola sovrapposizione per non perdere eventi

                if (inPrimoPiano != ultimaVista) {
                    ultimaVista = inPrimoPiano
                    Registro.i("blocco app: in primo piano $inPrimoPiano")
                }
                val bloccate = appBloccate(adesso)
                if (bloccate.isEmpty()) {
                    handler.post { nascondiCopertura() }
                    stopSelf()
                    return
                }

                val corrente = inPrimoPiano
                val fine = if (corrente != null) bloccate[corrente] else null
                if (corrente != null && fine != null) {
                    // Copre lo schermo con l'avviso e porta subito fuori dall'app bloccata.
                    // L'avviso resta finché non si tocca "Ho capito".
                    handler.post {
                        mostraCopertura(corrente, fine)
                        tornaAllaHome()
                    }
                }
            } catch (e: Exception) {
                // permesso tolto o errore momentaneo: si riprova al prossimo giro
            }
            try {
                Thread.sleep(700L)
            } catch (e: InterruptedException) {
                return
            }
        }
    }

    /** App con un blocco in corso, con l'ora di fine. */
    private fun appBloccate(adesso: Long): Map<String, Long> {
        val risultato = HashMap<String, Long>()
        Storage.carica(this).filter { it.bloccoInCorso(adesso) }.forEach { m ->
            m.app.forEach { pacchetto ->
                val gia = risultato[pacchetto]
                if (gia == null || m.fineBloccoMs > gia) risultato[pacchetto] = m.fineBloccoMs
            }
        }
        return risultato
    }

    private fun mostraCopertura(pacchetto: String, fineMs: Long) {
        if (copertura != null) return
        if (!Blocchi.sovrapposizioneConcessa(this)) return
        val wm = getSystemService(WindowManager::class.java)
        val densita = resources.displayMetrics.density
        val margine = (24 * densita).toInt()

        val titolo = TextView(this).apply {
            text = "App bloccata"
            textSize = 28f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
        }
        val orario = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(fineMs))
        val dettaglio = TextView(this).apply {
            text = "${Blocchi.nomeApp(this@BloccoAppService, pacchetto)} è bloccata fino alle $orario"
            textSize = 18f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(margine, margine, margine, margine)
        }
        val bottone = Button(this).apply {
            text = "Ho capito"
            setTextColor(0xFF0B1328.toInt())
            setBackgroundColor(0xFF3CD3C4.toInt())
            setOnClickListener {
                tornaAllaHome()
                nascondiCopertura()
            }
        }
        val contenitore = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(0xFF0B1328.toInt())
            setPadding(margine, margine, margine, margine)
            addView(titolo)
            addView(dettaglio)
            addView(bottone)
        }

        val tipo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }
        val parametri = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            tipo,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.OPAQUE
        )
        // L'avviso copre tutto lo schermo, anche dietro la barra di stato e quella di navigazione.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            parametri.fitInsetsTypes = 0
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            parametri.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        try {
            wm.addView(contenitore, parametri)
            copertura = contenitore
            Registro.i("blocco app: avviso mostrato per $pacchetto")
        } catch (e: Exception) {
            copertura = null
            Registro.i("blocco app: avviso non mostrato: $e")
        }
    }

    private fun nascondiCopertura() {
        val vista = copertura ?: return
        try {
            getSystemService(WindowManager::class.java).removeView(vista)
        } catch (e: Exception) {
        }
        copertura = null
    }

    private fun tornaAllaHome() {
        try {
            startActivity(
                Intent(Intent.ACTION_MAIN)
                    .addCategory(Intent.CATEGORY_HOME)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (e: Exception) {
            Registro.i("blocco app: ritorno alla Home non riuscito: $e")
        }
    }

    override fun onDestroy() {
        attivo = false
        thread?.interrupt()
        handler.post { nascondiCopertura() }
        super.onDestroy()
    }

    companion object {
        private const val CANALE = "sbarramento_servizio"
        private const val ID_NOTIFICA = 7001
    }
}
