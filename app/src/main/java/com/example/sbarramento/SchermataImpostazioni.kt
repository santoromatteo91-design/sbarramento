package com.example.sbarramento

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationManagerCompat

/** "adesso" serve solo a rileggere lo stato dei permessi quando si torna dalle impostazioni di Android. */
@Composable
fun SchermataImpostazioni(
    adesso: Long
) {
    val context = LocalContext.current
    val notificheOk = NotificationManagerCompat.from(context).areNotificationsEnabled()
    val utilizzoOk = Blocchi.accessoUtilizzoConcesso(context)
    val sopraOk = Blocchi.sovrapposizioneConcessa(context)
    val accessibilitaOk = BloccoSitiAccessibilita.attivo(context)
    var bloccaIndirizzi by remember { mutableStateOf(Impostazioni.bloccaIndirizzi(context)) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = "Impostazioni",
            color = Colori.Testo,
            fontSize = 24.sp,
            fontWeight = FontWeight.Bold
        )

        Sezione("Blocco") {
            Text("Un blocco avviato non si può annullare", color = Colori.Testo, fontSize = 15.sp)
            Text(
                text = "Finisce solo allo scadere del tempo. Durante il blocco non si possono neanche cambiare " +
                    "i siti, le app o la durata, né eliminare il sito.",
                color = Colori.TestoSecondario,
                fontSize = 12.sp
            )
        }

        Sezione("Severità del blocco dei siti") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Blocca sempre anche gli indirizzi", color = Colori.Testo, fontSize = 15.sp)
                    Text(
                        text = "Di norma l'app blocca i siti per nome, e i loro indirizzi solo nel primo minuto e mezzo " +
                            "(per chiudere le pagine già aperte). Accendilo solo se nel browser è attivo \"Usa DNS sicuro\": " +
                            "durante il blocco possono non aprirsi anche altri siti che usano gli stessi indirizzi.",
                        color = Colori.TestoSecondario,
                        fontSize = 12.sp
                    )
                }
                Switch(
                    checked = bloccaIndirizzi,
                    onCheckedChange = { valore ->
                        bloccaIndirizzi = valore
                        Impostazioni.impostaBloccaIndirizzi(context, valore)
                    },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Colori.Sfondo,
                        checkedTrackColor = Colori.Turchese
                    )
                )
            }
        }

        Sezione("Permessi") {
            RigaPermesso("Notifiche delle sveglie", notificheOk) { apriImpostazioniNotifiche(context) }
            RigaPermesso("Accesso all'utilizzo (blocco app)", utilizzoOk) { Blocchi.apriImpostazioniUtilizzo(context) }
            RigaPermesso("Mostra sopra altre app (blocco app)", sopraOk) { Blocchi.apriImpostazioniSovrapposizione(context) }
            RigaPermesso("Accessibilità (avviso sui siti bloccati)", accessibilitaOk) {
                BloccoSitiAccessibilita.apriImpostazioni(context)
            }
            Text(
                text = "Accessibilità è facoltativa: serve a coprire con un avviso le copie dei siti bloccati che il browser " +
                    "tiene in memoria. In Accessibilità apri \"App installate\", scegli \"Sbarramento: avviso siti bloccati\" e accendilo.",
                color = Colori.TestoSecondario,
                fontSize = 12.sp
            )
            Text(
                text = "Il permesso VPN, per bloccare i siti web, viene chiesto la prima volta che avvii un blocco.",
                color = Colori.TestoSecondario,
                fontSize = 12.sp
            )
        }

        Sezione("Limiti da conoscere") {
            Text(
                text = "Il blocco per nome funziona se in Android il DNS privato è su Automatico (o spento) e nel browser " +
                    "non è scelto a mano un provider in \"Usa DNS sicuro\". Altrimenti l'app può bloccare solo gli indirizzi " +
                    "conosciuti dei siti, che cambiano spesso: il blocco diventa debole. " +
                    "Chi spegne la VPN dalle impostazioni di Android sblocca i siti.",
                color = Colori.TestoSecondario,
                fontSize = 13.sp
            )
        }

        Sezione("Diagnostica filtro siti") {
            riga(
                "Filtro: " + when {
                    !StatoVpn.attiva -> "spento"
                    StatoVpn.filtraNomi -> "acceso (nomi dei siti e indirizzi)"
                    else -> "acceso (solo indirizzi)"
                }
            )
            val dnsPrivato = StatoVpn.dnsPrivato
            if (StatoVpn.attiva && dnsPrivato != null) {
                Text(
                    text = "In Android è impostato il DNS privato \"$dnsPrivato\": il filtro può bloccare solo gli " +
                        "indirizzi dei siti, non i nomi, e il blocco è debole. Metti il DNS privato su Automatico.",
                    color = Colori.Ambra,
                    fontSize = 12.sp
                )
            }
            riga(
                "Richieste DNS: ${StatoVpn.richieste.get()} · bloccate: ${StatoVpn.bloccate.get()} · " +
                    "inoltrate: ${StatoVpn.inoltrate.get()} · fallite: ${StatoVpn.fallite.get()}"
            )
            riga("Connessioni rifiutate: ${StatoVpn.rifiutate.get()} · indirizzi bloccati: ${StatoVpn.indirizzi}")
            riga("Ultimo sito richiesto: " + StatoVpn.ultimoDominio.ifEmpty { "nessuno" })
            val errore = StatoVpn.errore ?: StatoVpn.ultimoErrore.ifEmpty { null }
            if (errore != null) riga("Ultimo errore: $errore")
        }

        Sezione("Aiuto") {
            Text(
                text = "Telefono Verde Nazionale per il gioco d'azzardo (Istituto Superiore di Sanità): 800 55 88 22, gratuito, nei giorni feriali dalle 10 alle 16.",
                color = Colori.TestoSecondario,
                fontSize = 13.sp
            )
            OutlinedButton(
                onClick = {
                    context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:800558822")))
                },
                border = BorderStroke(1.dp, Colori.BordoChiaro)
            ) {
                Text("Chiama 800 55 88 22", color = Colori.Testo, fontSize = 13.sp)
            }
        }
    }
}

@Composable
private fun Sezione(titolo: String, contenuto: @Composable ColumnScope.() -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = Colori.Scheda),
        border = BorderStroke(1.dp, Colori.BordoScheda)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = titolo.uppercase(),
                color = Colori.TestoSecondario,
                fontSize = 11.sp,
                letterSpacing = 1.sp
            )
            contenuto()
        }
    }
}

@Composable
private fun riga(testo: String) {
    Text(testo, color = Colori.TestoSecondario, fontSize = 12.sp)
}

@Composable
private fun RigaPermesso(nome: String, concesso: Boolean, onApri: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(modifier = Modifier.weight(1f)) {
            Text(nome, color = Colori.Testo, fontSize = 14.sp)
            Text(
                text = if (concesso) "Concesso" else "Da concedere",
                color = if (concesso) Colori.Turchese else Colori.Ambra,
                fontSize = 12.sp
            )
        }
        if (!concesso) {
            TextButton(onClick = onApri) { Text("Apri", color = Colori.Turchese) }
        }
    }
}

private fun apriImpostazioniNotifiche(context: Context) {
    val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
    } else {
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
            .setData(Uri.fromParts("package", context.packageName, null))
    }
    context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}
