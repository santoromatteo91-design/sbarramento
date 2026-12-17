package com.example.sbarramento

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor

/** Colori della schermata scura (blu notte, turchese per il blocco, ambra per la sveglia). */
object Colori {
    val Sfondo = Color(0xFF0B1328)
    val SfondoAlto = Color(0xFF12203F)
    val Barra = Color(0xFF0E182F)
    val Scheda = Color(0xFF16233F)
    val BordoScheda = Color(0xFF263859)
    val BordoChiaro = Color(0xFF3A4F7A)
    val Testo = Color(0xFFF2F5FB)
    val TestoSecondario = Color(0xFF94A3BF)
    val Turchese = Color(0xFF3CD3C4)
    val TurchesePallido = Color(0xFF123B45)
    val Blu = Color(0xFF4C7DF0)
    val BluScuro = Color(0xFF1B3366)
    val Ambra = Color(0xFFF4B740)
    val AmbraPallido = Color(0xFF3B2F17)
    val Rosso = Color(0xFFFF6B6B)

    /** Un colore per ogni scheda, scelto in base alla posizione. */
    val Tessere = listOf(
        Color(0xFF2F5BD3),
        Color(0xFFC98A1C),
        Color(0xFF2E9E62),
        Color(0xFF6A4FD0)
    )
}

/** Come si disegnano la tessera con l'iniziale e il nome di una scheda. */
class StileMarchio(
    val tessera: Brush,
    val corsivo: Boolean,
    val coloreNome: Color
)

/**
 * Betflag ha un suo stile: blu dal chiaro allo scuro e scritta in grassetto corsivo.
 * (Colori approssimati: il sito non si lascia leggere da programmi automatici.)
 * Le altre schede usano un colore pieno scelto dalla posizione.
 */
fun stileMarchio(modulo: ModuloSito, indice: Int): StileMarchio {
    if (modulo.nome().contains("betflag", ignoreCase = true)) {
        return StileMarchio(
            tessera = Brush.linearGradient(listOf(Color(0xFF55B6FF), Color(0xFF0B4DB3))),
            corsivo = true,
            coloreNome = Color(0xFF8FCBFF)
        )
    }
    return StileMarchio(
        tessera = SolidColor(Colori.Tessere[indice % Colori.Tessere.size]),
        corsivo = false,
        coloreNome = Colori.Testo
    )
}

@Composable
fun TemaSbarramento(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Colori.Blu,
            onPrimary = Colori.Testo,
            background = Colori.Sfondo,
            onBackground = Colori.Testo,
            surface = Colori.Scheda,
            onSurface = Colori.Testo,
            onSurfaceVariant = Colori.TestoSecondario,
            outline = Colori.BordoScheda,
            error = Colori.Rosso
        ),
        content = content
    )
}

/** 01:45:00 */
fun formattaOre(secondi: Int): String {
    val s = secondi.coerceAtLeast(0)
    val ore = (s / 3600).toString().padStart(2, '0')
    val minuti = ((s % 3600) / 60).toString().padStart(2, '0')
    val sec = (s % 60).toString().padStart(2, '0')
    return "$ore:$minuti:$sec"
}

/** "2 h", "1 h 30 min", "30 min" */
fun testoDurataBreve(minuti: Int): String {
    val ore = minuti / 60
    val resto = minuti % 60
    return when {
        ore > 0 && resto > 0 -> "$ore h $resto min"
        ore > 0 -> "$ore h"
        else -> "$resto min"
    }
}

/** Tempo mancante in forma breve: "12m" oppure "40s". */
fun testoTraQuanto(millisecondi: Long): String {
    val secondi = ((millisecondi + 999) / 1000).coerceAtLeast(0)
    return if (secondi >= 60) "${(secondi + 59) / 60}m" else "${secondi}s"
}
