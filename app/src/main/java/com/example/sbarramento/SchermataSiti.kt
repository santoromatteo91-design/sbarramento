package com.example.sbarramento

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun SchermataSiti(
    moduli: List<ModuloSito>,
    adesso: Long,
    consentiAnnulla: Boolean,
    onAggiorna: (ModuloSito) -> Unit,
    onAggiungi: (ModuloSito) -> Unit,
    onElimina: (ModuloSito) -> Unit,
    onAvvia: (ModuloSito) -> Unit,
    onAnnulla: (ModuloSito) -> Unit,
    onSveglia: (ModuloSito, Boolean) -> Unit,
    onIntervallo: (ModuloSito, Int) -> Unit,
    onApriImpostazioni: () -> Unit
) {
    val context = LocalContext.current
    var idInModifica by remember { mutableStateOf<Int?>(null) }
    var bozza by remember { mutableStateOf<ModuloSito?>(null) }
    var daFermare by remember { mutableStateOf<ModuloSito?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "Sbarramento",
                        color = Colori.Testo,
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.width(8.dp))
                    Box(
                        modifier = Modifier
                            .size(26.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(Colori.TurchesePallido),
                        contentAlignment = Alignment.Center
                    ) {
                        IconaLucchetto(Colori.Turchese, 16.dp)
                    }
                }
                Text(
                    text = "Blocchi e sveglie indipendenti per sito",
                    color = Colori.TestoSecondario,
                    fontSize = 13.sp
                )
            }
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onApriImpostazioni),
                contentAlignment = Alignment.Center
            ) {
                IconaIngranaggio(Colori.TestoSecondario, 22.dp)
            }
        }

        moduli.forEachIndexed { indice, modulo ->
            key(modulo.id) {
                SchedaSito(
                    modulo = modulo,
                    adesso = adesso,
                    indice = indice,
                    onModifica = { idInModifica = modulo.id },
                    onAvvia = { onAvvia(modulo) },
                    onFermaBlocco = {
                        if (consentiAnnulla) {
                            daFermare = modulo
                        } else {
                            Toast.makeText(
                                context,
                                "L'annullamento è disattivato nelle impostazioni: il blocco finirà da solo",
                                Toast.LENGTH_LONG
                            ).show()
                        }
                    },
                    onSveglia = { accesa -> onSveglia(modulo, accesa) },
                    onIntervallo = { minuti -> onIntervallo(modulo, minuti) }
                )
            }
        }

        OutlinedButton(
            onClick = { bozza = ModuloSito(id = 0, durataMinuti = 60) },
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, Colori.Turchese),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = Colori.Turchese)
        ) {
            Text("+  AGGIUNGI SITO", fontSize = 13.sp, maxLines = 1)
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            colors = CardDefaults.cardColors(containerColor = Colori.Scheda),
            border = BorderStroke(1.dp, Colori.BordoScheda)
        ) {
            Text(
                text = "Sveglie periodiche indipendenti: attive solo per i siti abilitati.",
                color = Colori.TestoSecondario,
                fontSize = 12.sp,
                modifier = Modifier.padding(12.dp)
            )
        }
    }

    val inModifica = moduli.firstOrNull { it.id == idInModifica }
    if (inModifica != null) {
        DialogModifica(
            modulo = inModifica,
            inCorso = inModifica.bloccoInCorso(adesso),
            nuovo = false,
            onSalva = { modificato ->
                idInModifica = null
                onAggiorna(modificato)
            },
            onElimina = {
                idInModifica = null
                onElimina(inModifica)
            },
            onChiudi = { idInModifica = null }
        )
    }

    val daCreare = bozza
    if (daCreare != null) {
        DialogModifica(
            modulo = daCreare,
            inCorso = false,
            nuovo = true,
            onSalva = { creato ->
                bozza = null
                onAggiungi(creato)
            },
            onElimina = null,
            onChiudi = { bozza = null }
        )
    }

    val ferma = daFermare
    if (ferma != null) {
        AlertDialog(
            onDismissRequest = { daFermare = null },
            containerColor = Colori.Scheda,
            titleContentColor = Colori.Testo,
            textContentColor = Colori.Testo,
            title = { Text("Annullare il blocco?") },
            text = { Text("Il blocco è un impegno: annullandolo ora i siti e le app si sbloccano subito.") },
            confirmButton = {
                TextButton(onClick = {
                    daFermare = null
                    onAnnulla(ferma)
                }) { Text("Annulla blocco") }
            },
            dismissButton = {
                TextButton(onClick = { daFermare = null }) { Text("Continua il blocco") }
            }
        )
    }
}

@Composable
fun SchedaSito(
    modulo: ModuloSito,
    adesso: Long,
    indice: Int,
    onModifica: () -> Unit,
    onAvvia: () -> Unit,
    onFermaBlocco: () -> Unit,
    onSveglia: (Boolean) -> Unit,
    onIntervallo: (Int) -> Unit
) {
    val inCorso = modulo.bloccoInCorso(adesso)
    val secondi = if (inCorso) modulo.secondiResidui(adesso) else modulo.durataMinuti * 60
    val stile = stileMarchio(modulo, indice)
    val stileTesto = if (stile.corsivo) FontStyle.Italic else FontStyle.Normal

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = Colori.Scheda),
        border = BorderStroke(1.dp, Colori.BordoScheda)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(stile.tessera),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = modulo.nome().take(1).uppercase(),
                        color = Colori.Testo,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        fontStyle = stileTesto
                    )
                }
                Spacer(Modifier.width(10.dp))
                Text(
                    text = modulo.nome(),
                    color = stile.coloreNome,
                    fontSize = 20.sp,
                    fontWeight = if (stile.corsivo) FontWeight.Bold else FontWeight.SemiBold,
                    fontStyle = stileTesto,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = onModifica) {
                    Text("Modifica", color = Colori.TestoSecondario, fontSize = 13.sp)
                }
            }

            if (modulo.nota.isNotBlank()) {
                Text(
                    text = modulo.nota,
                    color = Colori.TestoSecondario,
                    fontSize = 13.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min)
            ) {
                // ---- Colonna BLOCCO ----
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    EtichettaColonna("BLOCCO")
                    Row(
                        modifier = Modifier.clickable(enabled = !inCorso, onClick = onModifica),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Blocco: ", color = Colori.Testo, fontSize = 14.sp)
                        Text(
                            text = formattaOre(secondi),
                            color = Colori.Turchese,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    if (inCorso) {
                        OutlinedButton(
                            onClick = onFermaBlocco,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, Colori.Turchese),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = Colori.TurchesePallido,
                                contentColor = Colori.Turchese
                            ),
                            contentPadding = PaddingValues(horizontal = 6.dp)
                        ) {
                            IconaLucchetto(Colori.Turchese, 16.dp)
                            Spacer(Modifier.width(5.dp))
                            Text("BLOCCO ATTIVO", fontSize = 12.sp, maxLines = 1)
                        }
                    } else {
                        Button(
                            onClick = onAvvia,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, Colori.Blu),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Colori.BluScuro,
                                contentColor = Colori.Testo
                            ),
                            contentPadding = PaddingValues(horizontal = 6.dp)
                        ) {
                            Text("AVVIA BLOCCO", fontSize = 12.sp, maxLines = 1)
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .width(1.dp)
                        .fillMaxHeight()
                        .background(Colori.BordoScheda)
                )

                // ---- Colonna SVEGLIA ----
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    EtichettaColonna("SVEGLIA OGNI")
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (modulo.svegliaAttiva) {
                            Text(
                                text = "${modulo.intervalloSvegliaMin} min",
                                color = Colori.Testo,
                                fontSize = 14.sp,
                                maxLines = 1,
                                modifier = Modifier.weight(1f)
                            )
                            IconaCampana(Colori.Ambra, 18.dp)
                        } else {
                            Pulsantino("−") { onIntervallo(modulo.intervalloSvegliaMin - PASSO_INTERVALLO) }
                            Text(
                                text = "${modulo.intervalloSvegliaMin} min",
                                color = Colori.Testo,
                                fontSize = 14.sp,
                                maxLines = 1,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.weight(1f)
                            )
                            Pulsantino("+") { onIntervallo(modulo.intervalloSvegliaMin + PASSO_INTERVALLO) }
                        }
                    }
                    if (modulo.svegliaAttiva) {
                        OutlinedButton(
                            onClick = { onSveglia(false) },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, Colori.Ambra),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = Colori.AmbraPallido,
                                contentColor = Colori.Ambra
                            ),
                            contentPadding = PaddingValues(horizontal = 6.dp)
                        ) {
                            Text("SVEGLIA ATTIVA", fontSize = 12.sp, maxLines = 1)
                        }
                        Text(
                            text = "Suona tra " + testoTraQuanto(modulo.prossimaSvegliaMs - adesso),
                            color = Colori.TestoSecondario,
                            fontSize = 12.sp,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else {
                        OutlinedButton(
                            onClick = { onSveglia(true) },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, Colori.BordoChiaro),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = Colori.Testo),
                            contentPadding = PaddingValues(horizontal = 6.dp)
                        ) {
                            Text("ATTIVA SVEGLIA", fontSize = 12.sp, maxLines = 1)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EtichettaColonna(testo: String) {
    Text(
        text = testo,
        color = Colori.TestoSecondario,
        fontSize = 11.sp,
        letterSpacing = 1.sp
    )
}

@Composable
private fun Pulsantino(testo: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(30.dp)
            .clip(RoundedCornerShape(8.dp))
            .border(1.dp, Colori.BordoChiaro, RoundedCornerShape(8.dp))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(testo, color = Colori.TestoSecondario, fontSize = 17.sp)
    }
}

/** Nome, siti web, app, nota e durata del blocco di un sito. */
@Composable
fun DialogModifica(
    modulo: ModuloSito,
    inCorso: Boolean,
    nuovo: Boolean,
    onSalva: (ModuloSito) -> Unit,
    onElimina: (() -> Unit)?,
    onChiudi: () -> Unit
) {
    val context = LocalContext.current
    var nome by remember { mutableStateOf(modulo.nomeSito) }
    var testoDomini by remember { mutableStateOf(modulo.domini.joinToString(", ")) }
    var app by remember { mutableStateOf(modulo.app) }
    var nota by remember { mutableStateOf(modulo.nota) }
    var testoDurata by remember { mutableStateOf(modulo.durataMinuti.toString()) }
    var mostraSelettoreApp by remember { mutableStateOf(false) }
    var chiediEliminazione by remember { mutableStateOf(false) }

    val minuti = testoDurata.toIntOrNull()
    val durataValida = minuti != null && minuti in 1..1440
    val domini = Domini.elenco(testoDomini)
    // Una scheda nuova deve avere un nome e almeno un sito web o un'app da bloccare.
    val completa = !nuovo || (nome.isNotBlank() && (domini.isNotEmpty() || app.isNotEmpty()))

    AlertDialog(
        onDismissRequest = onChiudi,
        containerColor = Colori.Scheda,
        titleContentColor = Colori.Testo,
        textContentColor = Colori.Testo,
        title = { Text(if (nuovo) "Nuovo sito" else "Modifica sito") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = nome,
                    onValueChange = { nome = it },
                    label = { Text("Nome sito") },
                    singleLine = true,
                    isError = nuovo && nome.isBlank(),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = testoDomini,
                    onValueChange = { testoDomini = it },
                    label = { Text("Siti web da bloccare") },
                    supportingText = {
                        Text(
                            when {
                                inCorso -> "Non modificabile durante il blocco."
                                domini.isEmpty() && nuovo -> "Scrivi un indirizzo (es. eurobet.it) o scegli un'app qui sotto."
                                domini.isEmpty() -> "Es. lottomatica.it. Aggiungi anche i domini alternativi."
                                else -> "Riconosciuti: " + domini.joinToString(", ")
                            }
                        )
                    },
                    enabled = !inCorso,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = if (app.isEmpty()) {
                            "Nessuna app scelta"
                        } else {
                            "App: " + app.joinToString(", ") { Blocchi.nomeApp(context, it) }
                        },
                        fontSize = 14.sp,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedButton(onClick = { mostraSelettoreApp = true }, enabled = !inCorso) {
                        Text("Scegli app")
                    }
                }
                OutlinedTextField(
                    value = testoDurata,
                    onValueChange = { testoDurata = it.filter { c -> c.isDigit() }.take(4) },
                    label = { Text("Durata del blocco (minuti)") },
                    supportingText = {
                        Text(
                            if (minuti != null && durataValida) {
                                testoDurataBreve(minuti)
                            } else {
                                "Da 1 a 1440 minuti."
                            }
                        )
                    },
                    singleLine = true,
                    enabled = !inCorso,
                    isError = !inCorso && !durataValida,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = nota,
                    onValueChange = { nota = it },
                    label = { Text("Nota personale") },
                    supportingText = { Text("Compare nella notifica della sveglia.") },
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth()
                )
                if (onElimina != null && !inCorso) {
                    TextButton(onClick = { chiediEliminazione = true }) {
                        Text("Elimina questo sito", color = Colori.Rosso)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = completa && (inCorso || durataValida),
                onClick = {
                    onSalva(
                        modulo.copy(
                            nomeSito = nome.trim(),
                            nota = nota.trim(),
                            domini = if (inCorso) modulo.domini else domini,
                            app = if (inCorso) modulo.app else app,
                            durataMinuti = if (!inCorso && minuti != null && durataValida) minuti else modulo.durataMinuti
                        )
                    )
                }
            ) { Text("Salva") }
        },
        dismissButton = {
            TextButton(onClick = onChiudi) { Text("Annulla") }
        }
    )

    if (chiediEliminazione && onElimina != null) {
        AlertDialog(
            onDismissRequest = { chiediEliminazione = false },
            containerColor = Colori.Scheda,
            titleContentColor = Colori.Testo,
            textContentColor = Colori.Testo,
            title = { Text("Eliminare ${modulo.nome()}?") },
            text = { Text("La scheda sparisce, con la sua sveglia. Puoi sempre aggiungerla di nuovo.") },
            confirmButton = {
                TextButton(onClick = {
                    chiediEliminazione = false
                    onElimina()
                }) { Text("Elimina", color = Colori.Rosso) }
            },
            dismissButton = {
                TextButton(onClick = { chiediEliminazione = false }) { Text("Tieni") }
            }
        )
    }

    if (mostraSelettoreApp) {
        SelettoreApp(
            suggerimento = nome,
            selezionate = app,
            onConferma = { scelte ->
                mostraSelettoreApp = false
                app = scelte
            },
            onChiudi = { mostraSelettoreApp = false }
        )
    }
}

@Composable
fun SelettoreApp(
    suggerimento: String,
    selezionate: List<String>,
    onConferma: (List<String>) -> Unit,
    onChiudi: () -> Unit
) {
    val context = LocalContext.current
    // Le app che hanno il nome del sito (es. "Sisal") compaiono in cima alla lista.
    val installate = remember {
        Blocchi.appInstallate(context).sortedByDescending {
            suggerimento.isNotBlank() && it.first.contains(suggerimento, ignoreCase = true)
        }
    }
    var scelte by remember { mutableStateOf(selezionate.toSet()) }

    AlertDialog(
        onDismissRequest = onChiudi,
        containerColor = Colori.Scheda,
        titleContentColor = Colori.Testo,
        textContentColor = Colori.Testo,
        title = { Text("Scegli le app da bloccare") },
        text = {
            LazyColumn(modifier = Modifier.heightIn(max = 400.dp)) {
                items(installate, key = { it.second }) { voce ->
                    val pacchetto = voce.second
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                scelte = if (pacchetto in scelte) scelte - pacchetto else scelte + pacchetto
                            }
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(checked = pacchetto in scelte, onCheckedChange = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(voce.first)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConferma(scelte.toList()) }) { Text("Fatto") }
        },
        dismissButton = {
            TextButton(onClick = onChiudi) { Text("Annulla") }
        }
    )
}
