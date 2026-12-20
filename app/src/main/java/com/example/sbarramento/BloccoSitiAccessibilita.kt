package com.example.sbarramento

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Durante un blocco guarda l'indirizzo mostrato dal browser. Se è un sito bloccato (per esempio una
 * copia "offline" tenuta in memoria dal browser) copre lo schermo con un avviso e apre una scheda vuota.
 * Non legge il contenuto delle pagine e non conserva nulla.
 */
class BloccoSitiAccessibilita : AccessibilityService() {

    private val handler = Handler(Looper.getMainLooper())
    private var copertura: View? = null
    private var ultimoControlloMs = 0L
    private var ultimoInterventoMs = 0L
    private var cache: List<ModuloSito> = emptyList()
    private var cacheMs = 0L

    override fun onServiceConnected() {
        Registro.i("accessibilità: servizio collegato")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val ora = SystemClock.elapsedRealtime()
        if (ora - ultimoControlloMs < 400L || ora - ultimoInterventoMs < 2500L) return
        ultimoControlloMs = ora
        try {
            controlla()
        } catch (e: Throwable) {
            Registro.i("accessibilità: controllo fallito: $e")
        }
    }

    private fun blocchiInCorso(): List<ModuloSito> {
        val ora = SystemClock.elapsedRealtime()
        if (ora - cacheMs > 1500L) {
            val adesso = System.currentTimeMillis()
            cache = Storage.carica(this).filter { it.bloccoInCorso(adesso) && it.domini.isNotEmpty() }
            cacheMs = ora
        }
        return cache
    }

    private fun controlla() {
        val blocchi = blocchiInCorso()
        if (blocchi.isEmpty()) return
        val radice = rootInActiveWindow ?: return
        val pacchetto = radice.packageName?.toString() ?: return
        if (pacchetto == packageName) return

        for (id in BARRE_INDIRIZZO) {
            val nodi = radice.findAccessibilityNodeInfosByViewId("$pacchetto:id/$id")
            if (nodi.isNullOrEmpty()) continue
            for (nodo in nodi) {
                if (nodo.isFocused) continue            // l'utente sta scrivendo: non si interviene
                val testo = nodo.text?.toString()?.trim() ?: continue
                if (testo.isEmpty() || testo.contains(' ')) continue
                val sito = Domini.normalizza(testo) ?: continue
                val blocco = blocchi.firstOrNull { Domini.inElenco(sito, it.domini.toSet()) } ?: continue
                intervieni(pacchetto, sito, blocco)
                return
            }
        }
    }

    private fun intervieni(browser: String, sito: String, blocco: ModuloSito) {
        ultimoInterventoMs = SystemClock.elapsedRealtime()
        Registro.i("accessibilità: sito bloccato $sito aperto in $browser")
        handler.post {
            mostraAvviso(blocco)
            // Una scheda vuota prende il posto della pagina bloccata; se il browser non la accetta, si torna alla Home.
            try {
                startActivity(
                    Intent(Intent.ACTION_VIEW, Uri.parse("about:blank"))
                        .setPackage(browser)
                        .putExtra("com.android.browser.application_id", packageName)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            } catch (e: Exception) {
                performGlobalAction(GLOBAL_ACTION_HOME)
            }
        }
    }

    private fun mostraAvviso(blocco: ModuloSito) {
        nascondiAvviso()
        val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val densita = resources.displayMetrics.density
        val margine = (28 * densita).toInt()
        val fine = SimpleDateFormat("HH:mm", Locale.ITALY).format(Date(blocco.fineBloccoMs))

        val titolo = TextView(this).apply {
            text = "Sito bloccato"
            textSize = 28f
            setTextColor(0xFFFFFFFF.toInt())
            gravity = Gravity.CENTER
        }
        val dettaglio = TextView(this).apply {
            text = "${blocco.nome()} è bloccato fino alle $fine."
            textSize = 17f
            setTextColor(0xFFB8C2D9.toInt())
            gravity = Gravity.CENTER
            setPadding(0, margine / 2, 0, margine)
        }
        val bottone = Button(this).apply {
            text = "Ho capito"
            setTextColor(0xFF0B1328.toInt())
            setBackgroundColor(0xFF3CD3C4.toInt())
            setOnClickListener { nascondiAvviso() }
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
        val parametri = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.OPAQUE
        )
        try {
            wm.addView(contenitore, parametri)
            copertura = contenitore
            Registro.i("accessibilità: avviso mostrato per ${blocco.nome()}")
            handler.postDelayed({ if (copertura === contenitore) nascondiAvviso() }, 8000L)
        } catch (e: Exception) {
            Registro.i("accessibilità: avviso non mostrato: $e")
        }
    }

    private fun nascondiAvviso() {
        val vista = copertura ?: return
        copertura = null
        try {
            (getSystemService(Context.WINDOW_SERVICE) as WindowManager).removeView(vista)
        } catch (e: Exception) {
        }
    }

    override fun onInterrupt() {}

    override fun onDestroy() {
        nascondiAvviso()
        super.onDestroy()
    }

    companion object {
        /** Nomi interni della barra dell'indirizzo nei browser più diffusi (Chrome, Brave, Edge, Samsung, Firefox, Opera…). */
        private val BARRE_INDIRIZZO = listOf(
            "url_bar",
            "location_bar_edit_text",
            "mozac_browser_toolbar_url_view",
            "url_field",
            "omnibarTextInput",
            "url"
        )

        fun attivo(context: Context): Boolean {
            val elenco = Settings.Secure.getString(
                context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ) ?: return false
            val nostro = ComponentName(context, BloccoSitiAccessibilita::class.java)
            return elenco.split(':').any { ComponentName.unflattenFromString(it) == nostro }
        }

        fun apriImpostazioni(context: Context) {
            try {
                context.startActivity(
                    Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            } catch (e: Exception) {
            }
        }
    }
}
