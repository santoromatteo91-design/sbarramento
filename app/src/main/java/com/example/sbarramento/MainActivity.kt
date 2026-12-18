package com.example.sbarramento

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        Allarmi.creaCanale(this)
        setContent {
            TemaSbarramento {
                var errore by remember { mutableStateOf(Errori.leggi(this)) }
                val testo = errore
                if (testo != null) {
                    SchermataErrore(testo) {
                        Errori.cancella(this)
                        errore = null
                    }
                } else {
                    SbarramentoApp()
                }
            }
        }
    }
}

/** Mostrata alla riapertura se l'app si era chiusa per un errore: il testo serve per la correzione. */
@Composable
fun SchermataErrore(testo: String, onContinua: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Colori.Sfondo)
            .padding(start = 16.dp, end = 16.dp, top = 48.dp, bottom = 32.dp)
    ) {
        Text("L'app si era chiusa per un errore", color = Colori.Testo, fontSize = 20.sp)
        Text(
            "Fai uno screenshot di questa pagina e invialo, poi tocca Continua.",
            color = Colori.TestoSecondario,
            fontSize = 14.sp,
            modifier = Modifier.padding(top = 6.dp, bottom = 10.dp)
        )
        Text(
            testo,
            color = Colori.Ambra,
            fontSize = 11.sp,
            lineHeight = 14.sp,
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
        )
        TextButton(onClick = onContinua) { Text("CONTINUA", color = Colori.Turchese) }
    }
}

private val NOMI_SCHEDE = listOf("Siti e sveglie", "Impostazioni")

@Composable
fun SbarramentoApp() {
    val context = LocalContext.current
    var moduli by remember { mutableStateOf(Storage.carica(context)) }
    var adesso by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var scheda by remember { mutableIntStateOf(0) }
    var consentiAnnulla by remember { mutableStateOf(Impostazioni.consentiAnnulla(context)) }
    var inAttesaVpn by remember { mutableStateOf<ModuloSito?>(null) }
    var mostraPermessiApp by remember { mutableStateOf(false) }
    var filtroMancante by remember { mutableStateOf(false) }
    var erroreFiltro by remember { mutableStateOf<String?>(null) }
    var dnsPrivato by remember { mutableStateOf<String?>(null) }

    fun salvaTutto(nuovi: List<ModuloSito>) {
        moduli = nuovi
        Storage.salva(context, nuovi)
    }

    fun avviaDavvero(m: ModuloSito) {
        val fine = System.currentTimeMillis() + m.durataMinuti * 60_000L
        val avviato = m.copy(bloccoAttivo = true, fineBloccoMs = fine)
        salvaTutto(moduli.map { if (it.id == m.id) avviato else it })
        Allarmi.programma(context, m.id, Allarmi.TIPO_BLOCCO, fine)
        Blocchi.sincronizza(context)
    }

    val lanciaVpn = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { risultato ->
        val m = inAttesaVpn
        inAttesaVpn = null
        if (m != null) {
            if (risultato.resultCode == Activity.RESULT_OK) {
                avviaDavvero(m)
            } else {
                Toast.makeText(
                    context,
                    "Senza il permesso VPN i siti web non si possono bloccare",
                    Toast.LENGTH_LONG
                ).show()
            }
        } else if (risultato.resultCode == Activity.RESULT_OK) {
            Blocchi.sincronizza(context)
        }
    }

    fun riattivaFiltro() {
        StatoVpn.errore = null
        val richiesta = VpnService.prepare(context)
        if (richiesta != null) lanciaVpn.launch(richiesta) else Blocchi.sincronizza(context)
    }

    val lanciaNotifiche = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    fun avvia(m: ModuloSito) {
        if (m.domini.isEmpty() && m.app.isEmpty()) {
            Toast.makeText(
                context,
                "Aggiungi almeno un sito web o un'app da bloccare (tasto Modifica)",
                Toast.LENGTH_LONG
            ).show()
            return
        }
        if (m.app.isNotEmpty() &&
            !(Blocchi.accessoUtilizzoConcesso(context) && Blocchi.sovrapposizioneConcessa(context))
        ) {
            mostraPermessiApp = true
            return
        }
        if (m.domini.isNotEmpty()) {
            val richiesta = VpnService.prepare(context)
            if (richiesta != null) {
                inAttesaVpn = m
                lanciaVpn.launch(richiesta)
                return
            }
        }
        avviaDavvero(m)
    }

    fun annulla(m: ModuloSito) {
        Allarmi.annulla(context, m.id, Allarmi.TIPO_BLOCCO)
        salvaTutto(moduli.map { if (it.id == m.id) it.copy(bloccoAttivo = false) else it })
        Blocchi.sincronizza(context)
    }

    fun aggiungiSito(m: ModuloSito) {
        val id = (moduli.maxOfOrNull { it.id } ?: 0) + 1
        salvaTutto(moduli + m.copy(id = id))
    }

    fun eliminaSito(m: ModuloSito) {
        Allarmi.annulla(context, m.id, Allarmi.TIPO_BLOCCO)
        Allarmi.annulla(context, m.id, Allarmi.TIPO_SVEGLIA)
        salvaTutto(moduli.filter { it.id != m.id })
        Blocchi.sincronizza(context)
    }

    fun cambiaSveglia(m: ModuloSito, accesa: Boolean) {
        val nuovo = if (accesa) {
            Allarmi.avviaSveglia(context, m)
        } else {
            Allarmi.annulla(context, m.id, Allarmi.TIPO_SVEGLIA)
            m.copy(svegliaAttiva = false)
        }
        salvaTutto(moduli.map { if (it.id == m.id) nuovo else it })
    }

    fun cambiaIntervallo(m: ModuloSito, minuti: Int) {
        val nuovo = minuti.coerceIn(INTERVALLO_MIN, INTERVALLO_MAX)
        salvaTutto(moduli.map { if (it.id == m.id) it.copy(intervalloSvegliaMin = nuovo) else it })
    }

    // All'apertura: riallinea i servizi di blocco e chiede il permesso per le notifiche.
    LaunchedEffect(Unit) {
        Blocchi.sincronizza(context)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            lanciaNotifiche.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    // Ogni mezzo secondo: aggiorna i conti alla rovescia, chiude i blocchi finiti e rilegge i dati,
    // che possono essere cambiati anche dal ricevitore delle sveglie quando l'app è in secondo piano.
    LaunchedEffect(Unit) {
        var giriSenzaFiltro = 0
        while (true) {
            delay(500L)
            adesso = System.currentTimeMillis()
            var attuali = Storage.carica(context)
            val scaduti = attuali.filter { it.bloccoAttivo && it.fineBloccoMs <= adesso }
            if (scaduti.isNotEmpty()) {
                attuali = attuali.map {
                    if (it.bloccoAttivo && it.fineBloccoMs <= adesso) it.copy(bloccoAttivo = false) else it
                }
                Storage.salva(context, attuali)
                Blocchi.sincronizza(context)
            }
            if (attuali != moduli) moduli = attuali

            // Se un blocco di siti è in corso ma il filtro non è acceso, si riprova e si avvisa.
            val serveFiltro = attuali.any { it.bloccoInCorso(adesso) && it.domini.isNotEmpty() }
            if (serveFiltro && !StatoVpn.attiva) {
                giriSenzaFiltro++
                if (giriSenzaFiltro % 10 == 4 && VpnService.prepare(context) == null) {
                    Blocchi.sincronizza(context)
                }
                if (giriSenzaFiltro >= 8) {
                    filtroMancante = true
                    erroreFiltro = StatoVpn.errore
                }
            } else {
                giriSenzaFiltro = 0
                filtroMancante = false
            }
            dnsPrivato = if (serveFiltro && StatoVpn.attiva) StatoVpn.dnsPrivato else null
        }
    }

    Scaffold(
        containerColor = Colori.Sfondo,
        bottomBar = {
            NavigationBar(containerColor = Colori.Barra) {
                NOMI_SCHEDE.forEachIndexed { i, nome ->
                    val colore = if (scheda == i) Colori.Turchese else Colori.TestoSecondario
                    NavigationBarItem(
                        selected = scheda == i,
                        onClick = { scheda = i },
                        icon = {
                            when (i) {
                                0 -> IconaLucchetto(colore)
                                else -> IconaIngranaggio(colore)
                            }
                        },
                        label = { Text(nome, fontSize = 12.sp) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = Colori.Turchese,
                            selectedTextColor = Colori.Turchese,
                            indicatorColor = Colori.TurchesePallido,
                            unselectedIconColor = Colori.TestoSecondario,
                            unselectedTextColor = Colori.TestoSecondario
                        )
                    )
                }
            }
        }
    ) { interno ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(listOf(Colori.SfondoAlto, Colori.Sfondo)))
                .padding(interno)
        ) {
            when (scheda) {
                0 -> SchermataSiti(
                    moduli = moduli,
                    adesso = adesso,
                    consentiAnnulla = consentiAnnulla,
                    onAggiorna = { nuovo ->
                        salvaTutto(moduli.map { if (it.id == nuovo.id) nuovo else it })
                    },
                    onAggiungi = { aggiungiSito(it) },
                    onElimina = { eliminaSito(it) },
                    onAvvia = { avvia(it) },
                    onAnnulla = { annulla(it) },
                    onSveglia = { m, accesa -> cambiaSveglia(m, accesa) },
                    onIntervallo = { m, minuti -> cambiaIntervallo(m, minuti) },
                    onApriImpostazioni = { scheda = 1 }
                )
                else -> SchermataImpostazioni(
                    adesso = adesso,
                    consentiAnnulla = consentiAnnulla,
                    onConsentiAnnulla = { valore ->
                        consentiAnnulla = valore
                        Impostazioni.impostaConsentiAnnulla(context, valore)
                    }
                )
            }
            val provider = dnsPrivato
            if (!filtroMancante && provider != null) {
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(12.dp)
                        .background(Colori.Ambra, RoundedCornerShape(14.dp))
                        .padding(start = 14.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Blocco dei siti debole", color = Colori.Sfondo, fontSize = 15.sp)
                        Text(
                            "In Android è attivo il DNS privato \"$provider\". Mettilo su Automatico: " +
                                "Impostazioni, Connessioni, Altre impostazioni di rete, DNS privato.",
                            color = Colori.Sfondo,
                            fontSize = 12.sp
                        )
                    }
                    TextButton(onClick = { Blocchi.apriImpostazioniRete(context) }) {
                        Text("APRI", color = Colori.Sfondo)
                    }
                }
            }
            if (filtroMancante) {
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(12.dp)
                        .background(Colori.Rosso, RoundedCornerShape(14.dp))
                        .padding(start = 14.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Filtro siti NON attivo", color = Color.White, fontSize = 15.sp)
                        Text(
                            erroreFiltro ?: "I siti bloccati si aprono ancora",
                            color = Color.White,
                            fontSize = 12.sp
                        )
                    }
                    TextButton(onClick = { riattivaFiltro() }) {
                        Text("ATTIVA", color = Color.White)
                    }
                }
            }
        }
    }

    if (mostraPermessiApp) {
        AlertDialog(
            onDismissRequest = { mostraPermessiApp = false },
            containerColor = Colori.Scheda,
            titleContentColor = Colori.Testo,
            textContentColor = Colori.Testo,
            title = { Text("Servono due permessi") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Per bloccare le app servono questi due permessi. " +
                            "Dopo averli concessi torna qui e premi di nuovo Avvia blocco."
                    )
                    val utilizzo = Blocchi.accessoUtilizzoConcesso(context)
                    val sopra = Blocchi.sovrapposizioneConcessa(context)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = if (utilizzo) "Accesso all'utilizzo: concesso" else "Accesso all'utilizzo: da concedere",
                            modifier = Modifier.weight(1f)
                        )
                        if (!utilizzo) {
                            TextButton(onClick = { Blocchi.apriImpostazioniUtilizzo(context) }) {
                                Text("Apri")
                            }
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = if (sopra) "Mostra sopra altre app: concesso" else "Mostra sopra altre app: da concedere",
                            modifier = Modifier.weight(1f)
                        )
                        if (!sopra) {
                            TextButton(onClick = { Blocchi.apriImpostazioniSovrapposizione(context) }) {
                                Text("Apri")
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { mostraPermessiApp = false }) { Text("Chiudi") }
            }
        )
    }
}

const val INTERVALLO_MIN = 5
const val INTERVALLO_MAX = 240
const val PASSO_INTERVALLO = 5
