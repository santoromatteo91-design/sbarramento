package com.example.sbarramento

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.DnsResolver
import android.net.LinkProperties
import android.net.Network
import android.net.VpnService
import android.os.Build
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.system.OsConstants
import androidx.annotation.RequiresApi
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** Stato del filtro, letto dall'interfaccia (avviso "filtro non attivo" e scheda Diagnostica). */
object StatoVpn {
    /** Vero quando il tunnel è davvero aperto. */
    @Volatile var attiva = false
    @Volatile var errore: String? = null
    @Volatile var indirizzi = 0

    /** Vero se il filtro vede anche i nomi dei siti; falso se può bloccare solo gli indirizzi. */
    @Volatile var filtraNomi = true

    /** Nome del provider se in Android è impostato un "DNS privato" fisso, altrimenti null. */
    @Volatile var dnsPrivato: String? = null

    val richieste = AtomicInteger()
    val bloccate = AtomicInteger()
    val inoltrate = AtomicInteger()
    val fallite = AtomicInteger()
    val rifiutate = AtomicInteger()
    @Volatile var ultimoDominio = ""
    @Volatile var ultimoErrore = ""

    fun azzera() {
        richieste.set(0); bloccate.set(0); inoltrate.set(0); fallite.set(0); rifiutate.set(0)
        ultimoDominio = ""; ultimoErrore = ""; errore = null
    }
}

/**
 * VPN locale che non porta fuori nessun dato. Blocca i siti in due modi:
 *
 * 1. Nomi: fa da "elenco telefonico" (DNS) per il telefono. Per i siti bloccati risponde
 *    "non esiste"; tutte le altre richieste le passa al DNS vero. È il blocco principale.
 * 2. Indirizzi: instrada verso se stessa gli indirizzi IP dei siti bloccati e rifiuta subito
 *    quelle connessioni. Gli indirizzi però sono spesso condivisi con altri siti e cambiano di
 *    continuo, quindi si usa solo: nel primo minuto e mezzo di un blocco (chiude le pagine già
 *    aperte), se l'utente lo chiede nelle impostazioni, o quando il punto 1 non è possibile.
 *
 * Tutto il resto del traffico non passa dalla VPN.
 *
 * Se in Android è impostato un "DNS privato" con un nome di provider, il punto 1 non è possibile
 * (Android non accetterebbe un altro DNS e nessun sito si aprirebbe più): in quel caso resta solo il punto 2.
 */
class BloccoVpnService : VpnService() {

    @Volatile private var tunnel: ParcelFileDescriptor? = null
    @Volatile private var attivo = false
    private var pool: ExecutorService? = null       // inoltro delle richieste DNS
    private var lavori: ExecutorService? = null     // creazione del tunnel, un lavoro alla volta
    private val handler = Handler(Looper.getMainLooper())

    @Volatile private var cacheDomini: Set<String> = emptySet()
    @Volatile private var cacheAggiornataMs = 0L
    @Volatile private var dnsVeri: List<String> = listOf(DNS_DI_RISERVA, DNS_DI_RISERVA_2)

    // Usati solo dal thread "lavori".
    private val indirizziNoti = HashMap<String, MutableSet<InetAddress>>()
    private var ultimaRicercaMs = 0L
    private var prossimaRicercaMs = 0L
    private var dnsPrivatoVisto: String? = null
    private var chiaveTunnel = ""

    private val controllo = object : Runnable {
        override fun run() {
            if (!attivo) return
            if (!esistonoBlocchiWeb()) {
                Registro.i("vpn: nessun blocco di siti in corso, mi fermo")
                ferma()
                return
            }
            aggiorna(false)
            handler.postDelayed(this, 5000L)
        }
    }

    /** Cambio di rete (Wi-Fi, dati mobili) o delle sue impostazioni: il tunnel va ricontrollato. */
    private val reteCambiata = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) = aggiorna(true)
        override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) = aggiorna(false)
    }

    override fun onCreate() {
        super.onCreate()
        istanza = this
    }

    /**
     * Chiude il tunnel e ferma il servizio. "stopService" da solo non basta: finché la VPN è aperta
     * Android tiene vivo il servizio, e il tunnel resterebbe acceso anche a blocco finito.
     */
    private fun ferma() {
        chiudi()
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                stopForeground(STOP_FOREGROUND_REMOVE)
            } else {
                @Suppress("DEPRECATION")
                stopForeground(true)
            }
        } catch (e: Exception) {
        }
        stopSelf()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        mostraNotifica()
        if (!attivo) {
            // Dopo un errore il filtro resta fermo finché l'utente non ha letto il messaggio.
            val erroreSalvato = Errori.leggi(this) != null
            val blocchi = esistonoBlocchiWeb()
            Registro.i("vpn: avvio richiesto, erroreSalvato=$erroreSalvato blocchiWeb=$blocchi")
            if (erroreSalvato || !blocchi) {
                ferma()
                return START_NOT_STICKY
            }
            avvia()
        } else {
            aggiorna(false)
        }
        return START_STICKY
    }

    private fun avvia() {
        attivo = true
        StatoVpn.azzera()
        pool = Executors.newFixedThreadPool(12)
        lavori = Executors.newSingleThreadExecutor()
        try {
            getSystemService(ConnectivityManager::class.java).registerDefaultNetworkCallback(reteCambiata)
        } catch (e: Exception) {
            Registro.i("vpn: controllo dei cambi di rete non disponibile: $e")
        }
        aggiorna(true)
        handler.postDelayed(controllo, 5000L)
    }

    private fun aggiorna(nuovaRicerca: Boolean) {
        try {
            lavori?.execute {
                try {
                    aggiornaTunnel(nuovaRicerca)
                } catch (e: Throwable) {
                    StatoVpn.errore = "${e.javaClass.simpleName}: ${e.message}"
                    Registro.i("vpn: aggiornamento fallito: $e")
                }
            }
        } catch (e: Exception) {
            // servizio in chiusura
        }
    }

    /** Domini dei blocchi in corso. */
    private fun dominiUtente(): Set<String> {
        val adesso = System.currentTimeMillis()
        return Storage.carica(this)
            .filter { it.bloccoInCorso(adesso) }
            .flatMap { it.domini }
            .toSet()
    }

    private fun aggiornaTunnel(nuovaRicerca: Boolean) {
        if (!attivo) return
        val domini = dominiUtente()
        if (domini.isEmpty()) return
        aggiornaDnsVeri()

        // Subito un tunnel con quello che si sa già: cercare gli indirizzi può richiedere tempo.
        if (tunnel == null) {
            costruisci()
            if (tunnel == null) return   // permesso VPN mancante: inutile proseguire
        }

        // Gli indirizzi dei siti cambiano spesso (reti di distribuzione): si cercano di nuovo a intervalli,
        // quando cambia la rete o il DNS, e si sommano a quelli già trovati.
        val ora = SystemClock.elapsedRealtime()
        val dnsPrivato = dnsPrivatoFisso()
        val richiesta = nuovaRicerca && ora - ultimaRicercaMs > 10_000L
        if (richiesta || indirizziNoti.keys != domini || dnsPrivato != dnsPrivatoVisto || ora >= prossimaRicercaMs) {
            dnsPrivatoVisto = dnsPrivato
            indirizziNoti.keys.retainAll(domini)
            var mancanti = false
            for (d in domini) {
                val noti = indirizziNoti.getOrPut(d) { LinkedHashSet() }
                var trovati = 0
                for (nome in listOf(d, "www.$d", "m.$d")) {
                    try {
                        // La nostra app è esclusa dalla VPN: questa ricerca usa il DNS vero.
                        val ip = InetAddress.getAllByName(nome)
                        noti.addAll(ip)
                        trovati += ip.size
                    } catch (e: Exception) {
                    }
                }
                if (trovati == 0) mancanti = true
            }
            ultimaRicercaMs = SystemClock.elapsedRealtime()
            prossimaRicercaMs = ultimaRicercaMs + when {
                mancanti -> RICERCA_BREVE_MS
                dnsPrivato != null -> RICERCA_MEDIA_MS
                else -> RINFRESCO_MS
            }
            Registro.i("vpn: indirizzi dei siti bloccati: " +
                indirizziNoti.map { (d, ip) -> "$d=${ip.map { it.hostAddress }}" })
        }
        if (!attivo) return
        costruisci()
    }

    /**
     * Vero nel primo minuto e mezzo di un blocco. In quel tempo si bloccano anche gli indirizzi dei siti:
     * serve a chiudere le pagine già aperte, che il browser ricorderebbe ancora per qualche decina di secondi.
     */
    private fun bloccoAppenaPartito(): Boolean {
        val adesso = System.currentTimeMillis()
        return Storage.carica(this).any {
            val trascorso = adesso - (it.fineBloccoMs - it.durataMinuti * 60_000L)
            it.bloccoInCorso(adesso) && it.domini.isNotEmpty() && trascorso >= 0L && trascorso < SPINTA_MS
        }
    }

    private fun bloccabile(ip: InetAddress): Boolean =
        !(ip.isLoopbackAddress || ip.isAnyLocalAddress || ip.isSiteLocalAddress ||
            ip.isLinkLocalAddress || ip.isMulticastAddress)

    /** Crea il tunnel, o lo ricrea se nel frattempo è cambiato qualcosa. Altrimenti non fa nulla. */
    private fun costruisci() {
        val dnsPrivato = dnsPrivatoFisso()
        val filtraNomi = dnsPrivato == null
        // Gli indirizzi si bloccano: all'inizio di ogni blocco, se l'utente lo ha chiesto nelle impostazioni,
        // e sempre quando i nomi non si possono filtrare (è l'unico blocco possibile).
        val conIndirizzi = !filtraNomi || Impostazioni.bloccaIndirizzi(this) || bloccoAppenaPartito()
        val tutti = if (conIndirizzi) {
            indirizziNoti.values.flatten().distinct().filter { bloccabile(it) }
        } else {
            emptyList()
        }
        val v4 = tutti.filterIsInstance<Inet4Address>().take(MAX_INDIRIZZI)
        val v6 = tutti.filterIsInstance<Inet6Address>().take(MAX_INDIRIZZI)
        val chiave = (dnsPrivato ?: "-") + "|" + (v4 + v6).mapNotNull { it.hostAddress }.sorted().joinToString(",")
        if (tunnel != null && chiave == chiaveTunnel) return

        // Va chiamato prima di ogni "establish": dopo un riavvio del telefono Android lo richiede di nuovo.
        val consenso = try {
            VpnService.prepare(this)
        } catch (e: Exception) {
            Registro.i("vpn: prepare fallito: $e")
            null
        }
        if (consenso != null) {
            StatoVpn.errore = "permesso VPN non concesso"
            Registro.i("vpn: permesso VPN non concesso")
            if (tunnel == null) handler.post { ferma() }
            return
        }

        val builder = Builder()
            .setSession("Sbarramento")
            .setMtu(1500)
            .setBlocking(true)
            .addAddress(IP_VPN, 32)
        try {
            builder.addDisallowedApplication(packageName)
        } catch (e: Exception) {
        }
        try {
            // Senza queste due righe Android taglierebbe tutto il traffico IPv6 del telefono.
            builder.allowFamily(OsConstants.AF_INET)
            builder.allowFamily(OsConstants.AF_INET6)
        } catch (e: Exception) {
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            // La VPN non deve far sembrare "a consumo" una rete Wi-Fi.
            builder.setMetered(false)
        }
        if (filtraNomi) {
            builder.addDnsServer(IP_DNS)
            builder.addRoute(IP_DNS, 32)
        }
        for (ip in v4) {
            try { builder.addRoute(ip, 32) } catch (e: Exception) { }
        }
        if (v6.isNotEmpty()) {
            try {
                builder.addAddress(IP6_VPN, 128)
                for (ip in v6) {
                    try { builder.addRoute(ip, 128) } catch (e: Exception) { }
                }
            } catch (e: Exception) {
            }
        }

        val fd: ParcelFileDescriptor? = try {
            builder.establish()
        } catch (e: Exception) {
            StatoVpn.errore = "${e.javaClass.simpleName}: ${e.message}"
            null
        }
        Registro.i("vpn: tunnel ${if (fd == null) "NON creato" else "creato"} filtraNomi=$filtraNomi " +
            "dnsPrivato=$dnsPrivato indirizzi=${v4.size}+${v6.size} errore=${StatoVpn.errore}")
        if (fd == null) {
            if (StatoVpn.errore == null) StatoVpn.errore = "Android non ha creato la VPN"
            if (tunnel == null) handler.post { ferma() }
            return
        }
        if (!attivo) {
            try { fd.close() } catch (e: Exception) { }
            return
        }
        val vecchio = tunnel
        tunnel = fd
        chiaveTunnel = chiave
        StatoVpn.attiva = true
        StatoVpn.errore = null
        StatoVpn.indirizzi = v4.size + v6.size
        StatoVpn.filtraNomi = filtraNomi
        StatoVpn.dnsPrivato = dnsPrivato
        Thread({ ciclo(fd) }, "sbarramento-tunnel").start()
        try { vecchio?.close() } catch (e: Exception) { }
    }

    private fun ciclo(fd: ParcelFileDescriptor) {
        val ingresso = FileInputStream(fd.fileDescriptor)
        val uscita = FileOutputStream(fd.fileDescriptor)
        val buffer = ByteArray(32767)
        try {
            while (attivo && tunnel === fd) {
                val n = ingresso.read(buffer)
                if (n < 0) break
                if (n == 0) continue
                gestisci(buffer.copyOf(n), uscita)
            }
        } catch (e: Throwable) {
            // tunnel chiuso: normale quando il servizio si ferma o il tunnel viene ricreato
        }
    }

    private fun gestisci(pacchetto: ByteArray, uscita: FileOutputStream) {
        val richiesta = DnsPacket.leggi(pacchetto)
        if (richiesta == null || !richiesta.ipDestinazione.contentEquals(BYTE_DNS)) {
            // Non è una richiesta al nostro DNS: è traffico verso un sito bloccato. Si rifiuta subito.
            val rst = DnsPacket.rispostaRst(pacchetto)
            if (rst != null) {
                StatoVpn.rifiutate.incrementAndGet()
                scrivi(uscita, rst)
            }
            return
        }
        StatoVpn.richieste.incrementAndGet()
        val nome = DnsPacket.nomeDomanda(richiesta.payload)
        if (nome != null) StatoVpn.ultimoDominio = nome

        if (nome != null && Domini.inElenco(nome, dominiBloccati())) {
            val risposta = DnsPacket.rispostaNonEsiste(richiesta.payload) ?: return
            StatoVpn.bloccate.incrementAndGet()
            scrivi(uscita, DnsPacket.impacchetta(richiesta, risposta))
            return
        }

        try {
            pool?.execute { inoltra(richiesta, uscita) }
        } catch (e: Exception) {
            // servizio in chiusura
        }
    }

    /** Passa la richiesta al DNS vero e rimanda indietro la risposta. */
    private fun inoltra(richiesta: PacchettoDns, uscita: FileOutputStream) {
        try {
            var esito = FALLITO
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) esito = inoltraConAndroid(richiesta, uscita)
            if (esito == FALLITO) esito = inoltraDiretto(richiesta, uscita)
            if (esito == RIUSCITO) StatoVpn.inoltrate.incrementAndGet() else StatoVpn.fallite.incrementAndGet()
        } catch (e: Throwable) {
            StatoVpn.fallite.incrementAndGet()
            StatoVpn.ultimoErrore = e.javaClass.simpleName
        }
    }

    /**
     * Usa il risolutore di Android sulla rete vera (la nostra app è esclusa dalla VPN):
     * segue da solo i cambi di rete e funziona anche quando la rete ha solo DNS IPv6.
     */
    @RequiresApi(Build.VERSION_CODES.Q)
    private fun inoltraConAndroid(richiesta: PacchettoDns, uscita: FileOutputStream): Int {
        val attesa = CountDownLatch(1)
        val risposta = arrayOfNulls<ByteArray>(1)
        val annulla = CancellationSignal()
        try {
            DnsResolver.getInstance().rawQuery(
                null,
                richiesta.payload,
                DnsResolver.FLAG_EMPTY,
                Executor { it.run() },
                annulla,
                object : DnsResolver.Callback<ByteArray> {
                    override fun onAnswer(answer: ByteArray, rcode: Int) {
                        risposta[0] = answer
                        attesa.countDown()
                    }

                    override fun onError(error: DnsResolver.DnsException) {
                        StatoVpn.ultimoErrore = "Android: ${error.message}"
                        attesa.countDown()
                    }
                }
            )
        } catch (e: Throwable) {
            StatoVpn.ultimoErrore = "Android: ${e.javaClass.simpleName}"
            return FALLITO
        }
        if (!attesa.await(8, TimeUnit.SECONDS)) {
            try { annulla.cancel() } catch (e: Exception) { }
            StatoVpn.ultimoErrore = "Android: nessuna risposta"
            return SCADUTO
        }
        val dati = risposta[0] ?: return FALLITO
        if (dati.size < 12) return FALLITO
        // La risposta deve portare lo stesso numero della richiesta.
        dati[0] = richiesta.payload[0]
        dati[1] = richiesta.payload[1]
        scrivi(uscita, DnsPacket.impacchetta(richiesta, dati))
        return RIUSCITO
    }

    /** Ripiego: chiede direttamente ai DNS della rete e, se non rispondono, a due DNS pubblici. */
    private fun inoltraDiretto(richiesta: PacchettoDns, uscita: FileOutputStream): Int {
        for (indirizzo in dnsVeri) {
            var socket: DatagramSocket? = null
            try {
                socket = DatagramSocket()
                protect(socket)   // questa richiesta esce dalla rete vera, non rientra nella VPN
                socket.soTimeout = 2000
                val server = InetAddress.getByName(indirizzo)
                socket.send(DatagramPacket(richiesta.payload, richiesta.payload.size, server, 53))
                val buffer = ByteArray(4096)
                val ricevuto = DatagramPacket(buffer, buffer.size)
                socket.receive(ricevuto)
                scrivi(uscita, DnsPacket.impacchetta(richiesta, buffer.copyOf(ricevuto.length)))
                return RIUSCITO
            } catch (e: Exception) {
                StatoVpn.ultimoErrore = "$indirizzo: ${e.javaClass.simpleName}"
            } finally {
                socket?.close()
            }
        }
        return FALLITO
    }

    private fun scrivi(uscita: FileOutputStream, pacchetto: ByteArray) {
        try {
            synchronized(uscita) { uscita.write(pacchetto) }
        } catch (e: Exception) {
            // tunnel sostituito o chiuso nel frattempo
        }
    }

    /** Domini dei blocchi in corso, riletti al massimo una volta al secondo. */
    private fun dominiBloccati(): Set<String> {
        val adesso = System.currentTimeMillis()
        if (adesso - cacheAggiornataMs > 1000L) {
            cacheDomini = dominiUtente() + CANARINO_FIREFOX
            cacheAggiornataMs = adesso
        }
        return cacheDomini
    }

    private fun esistonoBlocchiWeb(): Boolean {
        val adesso = System.currentTimeMillis()
        return Storage.carica(this).any { it.bloccoInCorso(adesso) && it.domini.isNotEmpty() }
    }

    private fun proprietaRete(): LinkProperties? =
        try {
            val cm = getSystemService(ConnectivityManager::class.java)
            val rete = cm.activeNetwork
            if (rete != null) cm.getLinkProperties(rete) else null
        } catch (e: Exception) {
            null
        }

    /** DNS della rete vera (per il ripiego), seguiti da due DNS pubblici. */
    private fun aggiornaDnsVeri() {
        val trovati = proprietaRete()?.dnsServers
            ?.filterIsInstance<Inet4Address>()
            ?.mapNotNull { it.hostAddress }
            ?: emptyList()
        dnsVeri = (trovati.filter { it != IP_DNS } + DNS_DI_RISERVA + DNS_DI_RISERVA_2).distinct()
    }

    /** Nome del provider se in Android il "DNS privato" è impostato su un nome fisso, altrimenti null. */
    private fun dnsPrivatoFisso(): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return null
        return try {
            proprietaRete()?.privateDnsServerName?.takeIf { it.isNotBlank() }
        } catch (e: Exception) {
            null
        }
    }

    /** Avviso fisso "blocco in corso": tiene vivo il servizio e gli permette di ripartire dopo un riavvio. */
    private fun mostraNotifica() {
        try {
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
                .setContentText("Blocco dei siti in corso")
                .setContentIntent(apriApp)
                .setOngoing(true)
                .build()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(ID_NOTIFICA, notifica, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            } else {
                startForeground(ID_NOTIFICA, notifica)
            }
        } catch (e: Exception) {
            Registro.i("vpn: avviso fisso non mostrato: $e")
        }
    }

    override fun onRevoke() {
        // L'utente ha spento la VPN dalle impostazioni di Android, o un'altra VPN ha preso il posto.
        Registro.i("vpn: revocata da Android")
        chiudi()
        super.onRevoke()
    }

    override fun onDestroy() {
        chiudi()
        if (istanza === this) istanza = null
        super.onDestroy()
    }

    private fun chiudi() {
        if (attivo) {
            Registro.i("vpn: chiusura. richieste=${StatoVpn.richieste.get()} bloccate=${StatoVpn.bloccate.get()} " +
                "inoltrate=${StatoVpn.inoltrate.get()} fallite=${StatoVpn.fallite.get()} rifiutate=${StatoVpn.rifiutate.get()} " +
                "ultimoErrore=${StatoVpn.ultimoErrore}")
        }
        attivo = false
        StatoVpn.attiva = false
        handler.removeCallbacks(controllo)
        try {
            getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(reteCambiata)
        } catch (e: Exception) {
        }
        pool?.shutdownNow()
        pool = null
        lavori?.shutdownNow()
        lavori = null
        try {
            tunnel?.close()
        } catch (e: Exception) {
        }
        tunnel = null
    }

    companion object {
        @Volatile private var istanza: BloccoVpnService? = null

        /** Da chiamare quando non ci sono più siti da bloccare: chiude subito il tunnel. */
        fun fermaSeAttivo() {
            istanza?.ferma()
        }

        private const val IP_VPN = "10.77.0.2"
        private const val IP_DNS = "10.77.0.1"
        private val BYTE_DNS = byteArrayOf(10, 77, 0, 1)
        private const val DNS_DI_RISERVA = "1.1.1.1"
        private const val DNS_DI_RISERVA_2 = "8.8.8.8"
        private const val IP6_VPN = "fd77::2"
        private const val MAX_INDIRIZZI = 96
        private const val RINFRESCO_MS = 3 * 60 * 1000L
        private const val RICERCA_MEDIA_MS = 45 * 1000L
        private const val RICERCA_BREVE_MS = 15 * 1000L
        private const val SPINTA_MS = 90 * 1000L

        // Se questo nome "non esiste", Firefox non attiva da solo il suo DNS cifrato, che salterebbe il filtro.
        private const val CANARINO_FIREFOX = "use-application-dns.net"

        private const val RIUSCITO = 1
        private const val FALLITO = 0
        private const val SCADUTO = -1

        private const val CANALE = "sbarramento_servizio"
        private const val ID_NOTIFICA = 7002
    }
}
