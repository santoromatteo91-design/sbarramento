package com.example.sbarramento

import android.app.Application
import android.content.Context
import android.util.Log
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter

/** Registra su file l'ultimo errore che ha chiuso l'app, così alla riapertura lo si può leggere. */
class App : Application() {
    override fun onCreate() {
        super.onCreate()
        val precedente = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, errore ->
            try {
                val testo = StringWriter()
                errore.printStackTrace(PrintWriter(testo))
                Errori.file(this).writeText("Thread: ${thread.name}\n$testo")
            } catch (e: Throwable) {
            }
            precedente?.uncaughtException(thread, errore)
        }
    }
}

/** Righe di registro (logcat, etichetta "Sbarramento"): servono a capire cosa succede durante le prove. */
object Registro {
    fun i(testo: String) {
        try {
            Log.i("Sbarramento", testo)
        } catch (e: Throwable) {
        }
    }
}

object Errori {
    fun file(context: Context): File = File(context.filesDir, "ultimo_errore.txt")

    fun leggi(context: Context): String? =
        try {
            val f = file(context)
            if (f.exists()) f.readText().take(6000) else null
        } catch (e: Throwable) {
            null
        }

    fun cancella(context: Context) {
        try {
            file(context).delete()
        } catch (e: Throwable) {
        }
    }
}
