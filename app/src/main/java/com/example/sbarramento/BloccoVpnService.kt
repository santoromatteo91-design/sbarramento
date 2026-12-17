package com.example.sbarramento

import android.content.Intent
import android.net.ConnectivityManager
import android.net.VpnService
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * VPN locale che non porta fuori nessun dato: instrada verso se stessa le richieste DNS
 * (il "elenco telefonico" di Internet) e gli indirizzi dei siti bloccati. Per i siti bloccati
 * risponde "non esiste" e scarta i pacchetti; le altre richieste DNS le gira al DNS vero.
 * Tutto il resto del traffico non passa dalla VPN.
 */
object StatoVpn {
    /** Vero quando il tunnel è davvero aperto. Serve all'interfaccia per avvisare se il filtro non c'è. */
    @Volatile var attiva = false
    @Volatile var errore: String? = null
    @Volatile var indirizzi = 0
}

class BloccoVpnService : VpnService() {

    @Volatile private var tunnel: ParcelFileDescriptor? = null
    private var thread: Thread? = null
    private var pool: ExecutorService? = null
    private val handler = Handler(Looper.getMainLooper())

    @Volatile private var attivo = false
    @Volatile private var cacheDomini: Set<String> = emptySet()
    @Volatile private var cacheAggiornataMs = 0L
    @Volatile private var dominiTunnel: Set<String> = emptySet()
    @Volatile private var ricostruitoMs = 0L
    @Volatile private var inRicostruzione = false

    private val controllo = object : Runnable {
        override fun run() {
            if (!attivo) return
            if (!esistonoBlocchiWeb()) {
                stopSelf()
                return
            }
            // Blocchi cambiati, oppure indirizzi da rinfrescare: si ricrea il tunnel.
            val vecchi = System.currentTimeMillis() - ricostruitoMs > RINFRESCO_MS
            if (ricostruitoMs > 0L && (dominiUtente() != dominiTunnel || vecchi)) ricostruisciInBackground()
            handler.postDelayed(this, 5000L)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!attivo) {
            // Dopo un errore il filtro resta fermo finché l'utente non ha letto il messaggio.
            if (Errori.leggi(this) != null || !esistonoBlocchiWeb() || !avvia()) {
                stopSelf()
                return START_NOT_STICKY
            }
        }
        return START_STICKY
    }

    private fun avvia(): Boolean {
        attivo = true
        pool = Executors.newFixedThreadPool(4)
        ricostruisciInBackground()
        handler.postDelayed(controllo, 5000L)
        return true
    }

    /** Domini dei blocchi in corso (senza i servizi di DNS cifrato). */
    private fun dominiUtente(): Set<String> {
        val adesso = System.currentTimeMillis()
        return Storage.carica(this)
            .filter { it.bloccoInCorso(adesso) }
            .flatMap { it.domini }
            .toSet()
    }

    private fun ricostruisciInBackground() {
        if (inRicostruzione) return
        inRicostruzione = true
        Thread({
            try {
                ricostruisci(dominiUtente())
            } catch (e: Throwable) {
                StatoVpn.errore = "${e.javaClass.simpleName}: ${e.message}"
            } finally {
                inRicostruzione = false
            }
        }, "sbarramento-vpn").start()
    }

    /**
     * Crea (o ricrea) il tunnel. Oltre alle richieste DNS, instrada nel tunnel anche gli indirizzi IP
     * dei siti bloccati: quei pacchetti vengono semplicemente scartati. Così il blocco regge anche se
     * il browser ha l'indirizzo già in memoria o usa un "DNS sicuro" che salta il nostro filtro.
     */
    private fun ricostruisci(domini: Set<String>) {
        val dnsVero = trovaDnsVero()
        val indirizzi = LinkedHashSet<InetAddress>()
        for (d in domini) {
            for (nome in listOf(d, "www.$d")) {
                try {
                    // La nostra app è esclusa dalla VPN: questa ricerca usa il DNS vero.
                    indirizzi.addAll(InetAddress.getAllByName(nome))
                } catch (e: Exception) {
                }
            }
        }
        if (!attivo) return

        val builder = Builder()
            .setSession("Sbarramento")
            .setMtu(1500)
            .setBlocking(true)
            .addAddress(IP_VPN, 32)
            .addDnsServer(IP_DNS)
            .addRoute(IP_DNS, 32)
        try {
            builder.addDisallowedApplication(packageName)
        } catch (e: Exception) {
        }
        val v4 = indirizzi.filterIsInstance<Inet4Address>().take(MAX_INDIRIZZI)
        val v6 = indirizzi.filterIsInstance<Inet6Address>().take(MAX_INDIRIZZI)
        for (ip in v4) {
            if (ip.isLoopbackAddress || ip.isAnyLocalAddress || ip.isSiteLocalAddress) continue
            try { builder.addRoute(ip, 32) } catch (e: Exception) { }
        }
        if (v6.isNotEmpty()) {
            try {
                builder.addAddress(IP6_VPN, 128)
                for (ip in v6) {
                    if (ip.isLoopbackAddress || ip.isAnyLocalAddress || ip.isLinkLocalAddress) continue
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
        if (fd == null) {
            // Senza il permesso VPN non parte.
            if (StatoVpn.errore == null) StatoVpn.errore = "permesso VPN non concesso"
            if (tunnel == null) handler.post { stopSelf() }
            return
        }
        if (!attivo) {
            try { fd.close() } catch (e: Exception) { }
            return
        }
        val vecchio = tunnel
        tunnel = fd
        dominiTunnel = domini
        ricostruitoMs = System.currentTimeMillis()
        StatoVpn.attiva = true
        StatoVpn.errore = null
        StatoVpn.indirizzi = v4.size + v6.size
        thread = Thread({ ciclo(fd, dnsVero) }, "sbarramento-dns").also { it.start() }
        try { vecchio?.close() } catch (e: Exception) { }
    }

    private fun ciclo(fd: ParcelFileDescriptor, dnsVero: String) {
        val ingresso = FileInputStream(fd.fileDescriptor)
        val uscita = FileOutputStream(fd.fileDescriptor)
        val buffer = ByteArray(32767)
        try {
            while (attivo && tunnel === fd) {
                val n = ingresso.read(buffer)
                if (n < 0) break
                if (n == 0) continue
                // I pacchetti che non sono richieste DNS (traffico verso i siti bloccati) vengono scartati.
                gestisci(buffer.copyOf(n), uscita, dnsVero)
            }
        } catch (e: Throwable) {
            // tunnel chiuso: normale quando il servizio si ferma o il tunnel viene ricreato
        }
    }

    private fun gestisci(pacchetto: ByteArray, uscita: FileOutputStream, dnsVero: String) {
        val richiesta = DnsPacket.leggi(pacchetto) ?: return
        val nome = DnsPacket.nomeDomanda(richiesta.payload)

        if (nome != null && Domini.inElenco(nome, dominiBloccati())) {
            val risposta = DnsPacket.rispostaNonEsiste(richiesta.payload) ?: return
            scrivi(uscita, DnsPacket.impacchetta(richiesta, risposta))
            return
        }

        pool?.execute {
            var socket: DatagramSocket? = null
            try {
                socket = DatagramSocket()
                protect(socket)   // questa richiesta esce dalla rete vera, non rientra nella VPN
                socket.soTimeout = 4000
                val server = InetAddress.getByName(dnsVero)
                socket.send(DatagramPacket(richiesta.payload, richiesta.payload.size, server, 53))
                val buffer = ByteArray(4096)
                val ricevuto = DatagramPacket(buffer, buffer.size)
                socket.receive(ricevuto)
                scrivi(uscita, DnsPacket.impacchetta(richiesta, buffer.copyOf(ricevuto.length)))
            } catch (e: Exception) {
                // nessuna risposta: l'app che ha chiesto riproverà
            } finally {
                socket?.close()
            }
        }
    }

    private fun scrivi(uscita: FileOutputStream, pacchetto: ByteArray) {
        synchronized(uscita) { uscita.write(pacchetto) }
    }

    /** Domini dei blocchi in corso, più i servizi "DNS cifrato" che altrimenti aggirerebbero il filtro. */
    private fun dominiBloccati(): Set<String> {
        val adesso = System.currentTimeMillis()
        if (adesso - cacheAggiornataMs > 1000L) {
            val utente = Storage.carica(this)
                .filter { it.bloccoInCorso(adesso) }
                .flatMap { it.domini }
            cacheDomini = (utente + DNS_CIFRATO).toSet()
            cacheAggiornataMs = adesso
        }
        return cacheDomini
    }

    private fun esistonoBlocchiWeb(): Boolean {
        val adesso = System.currentTimeMillis()
        return Storage.carica(this).any { it.bloccoInCorso(adesso) && it.domini.isNotEmpty() }
    }

    /** DNS usato dal telefono prima di accendere la VPN; se non si trova, 1.1.1.1. */
    private fun trovaDnsVero(): String {
        return try {
            val cm = getSystemService(ConnectivityManager::class.java)
            val rete = cm.activeNetwork
            val proprieta = if (rete != null) cm.getLinkProperties(rete) else null
            proprieta?.dnsServers
                ?.firstOrNull { it is Inet4Address }
                ?.hostAddress
                ?: DNS_DI_RISERVA
        } catch (e: Exception) {
            DNS_DI_RISERVA
        }
    }

    override fun onRevoke() {
        // L'utente ha spento la VPN dalle impostazioni di Android.
        chiudi()
        super.onRevoke()
    }

    override fun onDestroy() {
        chiudi()
        super.onDestroy()
    }

    private fun chiudi() {
        attivo = false
        StatoVpn.attiva = false
        handler.removeCallbacks(controllo)
        pool?.shutdownNow()
        pool = null
        try {
            tunnel?.close()
        } catch (e: Exception) {
        }
        tunnel = null
    }

    companion object {
        private const val IP_VPN = "10.77.0.2"
        private const val IP_DNS = "10.77.0.1"
        private const val DNS_DI_RISERVA = "1.1.1.1"
        private const val IP6_VPN = "fd77::2"
        private const val MAX_INDIRIZZI = 64
        private const val RINFRESCO_MS = 10 * 60 * 1000L

        private val DNS_CIFRATO = listOf(
            "dns.google",
            "cloudflare-dns.com",
            "dns.quad9.net",
            "doh.opendns.com",
            "dns.adguard.com",
            "dns.nextdns.io",
            "doh.dns.sb"
        )
    }
}
