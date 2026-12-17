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
import java.net.InetAddress
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * VPN locale che non porta fuori nessun dato: instrada verso se stessa solo le richieste DNS
 * (il "elenco telefonico" di Internet). Per i siti bloccati risponde "non esiste"; tutte le altre
 * richieste le gira al DNS vero. Tutto il resto del traffico non passa dalla VPN.
 */
class BloccoVpnService : VpnService() {

    private var tunnel: ParcelFileDescriptor? = null
    private var thread: Thread? = null
    private var pool: ExecutorService? = null
    private val handler = Handler(Looper.getMainLooper())

    @Volatile private var attivo = false
    @Volatile private var cacheDomini: Set<String> = emptySet()
    @Volatile private var cacheAggiornataMs = 0L

    private val controllo = object : Runnable {
        override fun run() {
            if (!attivo) return
            if (!esistonoBlocchiWeb()) {
                stopSelf()
                return
            }
            handler.postDelayed(this, 5000L)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!attivo) {
            if (!esistonoBlocchiWeb() || !avvia()) {
                stopSelf()
                return START_NOT_STICKY
            }
        }
        return START_STICKY
    }

    private fun avvia(): Boolean {
        val dnsVero = trovaDnsVero()
        val builder = Builder()
            .setSession("Sbarramento")
            .setMtu(1500)
            .setBlocking(true)
            .addAddress(IP_VPN, 32)
            .addDnsServer(IP_DNS)
            .addRoute(IP_DNS, 32)    // solo le richieste DNS entrano nel tunnel

        val fd: ParcelFileDescriptor? = try {
            builder.establish()
        } catch (e: Exception) {
            null
        }
        if (fd == null) return false   // senza il permesso VPN non parte

        tunnel = fd
        attivo = true
        pool = Executors.newFixedThreadPool(4)
        thread = Thread({ ciclo(fd, dnsVero) }, "sbarramento-dns").also { it.start() }
        handler.postDelayed(controllo, 5000L)
        return true
    }

    private fun ciclo(fd: ParcelFileDescriptor, dnsVero: String) {
        val ingresso = FileInputStream(fd.fileDescriptor)
        val uscita = FileOutputStream(fd.fileDescriptor)
        val buffer = ByteArray(32767)
        try {
            while (attivo) {
                val n = ingresso.read(buffer)
                if (n < 0) break
                if (n == 0) continue
                gestisci(buffer.copyOf(n), uscita, dnsVero)
            }
        } catch (e: Exception) {
            // tunnel chiuso: normale quando il servizio si ferma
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
