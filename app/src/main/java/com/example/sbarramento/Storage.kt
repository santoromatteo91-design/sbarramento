package com.example.sbarramento

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * Un "sito" della schermata: nome, siti web e app da bloccare per un tempo fisso,
 * più una sveglia periodica indipendente (ogni N minuti) che porta una nota.
 */
data class ModuloSito(
    val id: Int,
    val nomeSito: String = "",
    val nota: String = "",
    val domini: List<String> = emptyList(),
    val app: List<String> = emptyList(),   // nomi di pacchetto Android, es. com.instagram.android
    val durataMinuti: Int = 60,
    val bloccoAttivo: Boolean = false,
    val fineBloccoMs: Long = 0L,
    val svegliaAttiva: Boolean = false,
    val intervalloSvegliaMin: Int = 15,
    val prossimaSvegliaMs: Long = 0L
)

fun ModuloSito.bloccoInCorso(adesso: Long): Boolean = bloccoAttivo && fineBloccoMs > adesso

fun ModuloSito.secondiResidui(adesso: Long): Int =
    if (bloccoInCorso(adesso)) ((fineBloccoMs - adesso + 999) / 1000).toInt() else 0

fun ModuloSito.nome(): String = nomeSito.ifBlank { "Sito $id" }

object Storage {
    private const val PREFS = "sbarramento"
    private const val CHIAVE = "moduli_v3"

    /** Le quattro schede di partenza, ognuna con il proprio sito già inserito. */
    fun predefiniti(): List<ModuloSito> = listOf(
        ModuloSito(id = 1, nomeSito = "Lottomatica", domini = listOf("lottomatica.it"), durataMinuti = 120),
        ModuloSito(id = 2, nomeSito = "Planetwin365", domini = listOf("planetwin365.it"), durataMinuti = 120),
        ModuloSito(id = 3, nomeSito = "Sisal", domini = listOf("sisal.it"), durataMinuti = 60),
        ModuloSito(id = 4, nomeSito = "Betflag", domini = listOf("betflag.it"), durataMinuti = 30)
    )

    fun carica(context: Context): List<ModuloSito> {
        val testo = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(CHIAVE, null) ?: return predefiniti()
        return try {
            val array = JSONArray(testo)
            val lista = (0 until array.length()).map { i ->
                val o = array.getJSONObject(i)
                ModuloSito(
                    id = o.getInt("id"),
                    nomeSito = o.optString("nomeSito", ""),
                    nota = o.optString("nota", ""),
                    domini = leggiLista(o.optJSONArray("domini")),
                    app = leggiLista(o.optJSONArray("app")),
                    durataMinuti = o.optInt("durataMinuti", 60),
                    bloccoAttivo = o.optBoolean("bloccoAttivo", false),
                    fineBloccoMs = o.optLong("fineBloccoMs", 0L),
                    svegliaAttiva = o.optBoolean("svegliaAttiva", false),
                    intervalloSvegliaMin = o.optInt("intervalloSvegliaMin", 15),
                    prossimaSvegliaMs = o.optLong("prossimaSvegliaMs", 0L)
                )
            }
            lista   // anche vuota: chi ha tolto tutte le schede non le ritrova
        } catch (e: Exception) {
            predefiniti()
        }
    }

    fun salva(context: Context, moduli: List<ModuloSito>) {
        val array = JSONArray()
        moduli.forEach { m ->
            array.put(
                JSONObject().apply {
                    put("id", m.id)
                    put("nomeSito", m.nomeSito)
                    put("nota", m.nota)
                    put("domini", JSONArray(m.domini))
                    put("app", JSONArray(m.app))
                    put("durataMinuti", m.durataMinuti)
                    put("bloccoAttivo", m.bloccoAttivo)
                    put("fineBloccoMs", m.fineBloccoMs)
                    put("svegliaAttiva", m.svegliaAttiva)
                    put("intervalloSvegliaMin", m.intervalloSvegliaMin)
                    put("prossimaSvegliaMs", m.prossimaSvegliaMs)
                }
            )
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(CHIAVE, array.toString())
            .apply()
    }

    private fun leggiLista(array: JSONArray?): List<String> {
        if (array == null) return emptyList()
        return (0 until array.length()).map { array.getString(it) }
    }
}

/** Opzioni dell'app (scheda "Impostazioni"). */
object Impostazioni {
    private const val PREFS = "sbarramento_impostazioni"
    private const val CONSENTI_ANNULLA = "consenti_annulla"
    private const val BLOCCA_INDIRIZZI = "blocca_indirizzi"

    /** Se è spenta, un blocco avviato non si può più fermare dall'app prima della fine. */
    fun consentiAnnulla(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(CONSENTI_ANNULLA, true)

    /**
     * Se è accesa, per tutta la durata del blocco vengono bloccati anche gli indirizzi dei siti:
     * regge anche se il browser usa un DNS cifrato, ma ferma altri siti ospitati sugli stessi indirizzi.
     */
    fun bloccaIndirizzi(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(BLOCCA_INDIRIZZI, false)

    fun impostaBloccaIndirizzi(context: Context, valore: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(BLOCCA_INDIRIZZI, valore)
            .apply()
    }

    fun impostaConsentiAnnulla(context: Context, valore: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(CONSENTI_ANNULLA, valore)
            .apply()
    }
}
