package com.example.sbarramento

/** Una richiesta DNS (IPv4 + UDP, porta 53) letta dal tunnel della VPN. */
class PacchettoDns(
    val ipOrigine: ByteArray,
    val ipDestinazione: ByteArray,
    val portaOrigine: Int,
    val portaDestinazione: Int,
    val payload: ByteArray
)

/** Lettura e costruzione dei pacchetti: nessuna dipendenza da Android, quindi verificabile da sola. */
object DnsPacket {

    private fun u8(b: ByteArray, i: Int): Int = b[i].toInt() and 0xFF
    private fun u16(b: ByteArray, i: Int): Int = (u8(b, i) shl 8) or u8(b, i + 1)

    /** Restituisce la richiesta DNS contenuta nel pacchetto IP, oppure null se non lo è. */
    fun leggi(p: ByteArray): PacchettoDns? {
        if (p.size < 28) return null
        if ((u8(p, 0) shr 4) != 4) return null            // solo IPv4
        val ihl = (u8(p, 0) and 0x0F) * 4
        if (ihl < 20 || p.size < ihl + 8) return null
        if (u8(p, 9) != 17) return null                   // solo UDP
        val portaDest = u16(p, ihl + 2)
        if (portaDest != 53) return null
        val portaOrig = u16(p, ihl)
        val totale = minOf(u16(p, 2), p.size)
        val inizioPayload = ihl + 8
        if (totale <= inizioPayload) return null
        return PacchettoDns(
            ipOrigine = p.copyOfRange(12, 16),
            ipDestinazione = p.copyOfRange(16, 20),
            portaOrigine = portaOrig,
            portaDestinazione = portaDest,
            payload = p.copyOfRange(inizioPayload, totale)
        )
    }

    /** Posizione del byte subito dopo il nome della prima domanda, oppure -1. */
    private fun fineNome(d: ByteArray): Int {
        var i = 12
        while (i < d.size) {
            val len = u8(d, i)
            if (len == 0) return i + 1
            if ((len and 0xC0) != 0) return -1
            i += 1 + len
        }
        return -1
    }

    /** Nome richiesto dalla prima domanda, in minuscolo e senza punto finale. */
    fun nomeDomanda(d: ByteArray): String? {
        if (d.size < 17) return null
        if (u16(d, 4) < 1) return null                    // QDCOUNT
        var i = 12
        val sb = StringBuilder()
        while (i < d.size) {
            val len = u8(d, i)
            if (len == 0) return sb.toString().lowercase()
            if ((len and 0xC0) != 0) return null
            if (i + 1 + len > d.size) return null
            if (sb.isNotEmpty()) sb.append('.')
            sb.append(String(d, i + 1, len, Charsets.ISO_8859_1))
            i += 1 + len
        }
        return null
    }

    /** Risposta "il dominio non esiste" (NXDOMAIN) alla richiesta data. */
    fun rispostaNonEsiste(q: ByteArray): ByteArray? {
        val fine = fineNome(q)
        if (fine < 0 || fine + 4 > q.size) return null
        val r = q.copyOfRange(0, fine + 4)                // intestazione + prima domanda
        val opcode = u8(q, 2) and 0x78
        val rd = u8(q, 2) and 0x01
        r[2] = (0x80 or opcode or rd).toByte()            // QR=1
        r[3] = (0x80 or 0x03).toByte()                    // RA=1, RCODE=3 (NXDOMAIN)
        r[4] = 0; r[5] = 1                                // QDCOUNT=1
        for (k in 6..11) r[k] = 0                         // nessuna risposta, nessun record extra
        return r
    }

    /** Racchiude la risposta DNS in un pacchetto IPv4/UDP diretto a chi ha fatto la richiesta. */
    fun impacchetta(richiesta: PacchettoDns, dati: ByteArray): ByteArray {
        val lunghezzaUdp = 8 + dati.size
        val totale = 20 + lunghezzaUdp
        val r = ByteArray(totale)
        r[0] = 0x45.toByte()
        r[2] = (totale shr 8).toByte()
        r[3] = totale.toByte()
        r[6] = 0x40.toByte()                              // Don't Fragment
        r[8] = 64                                         // TTL
        r[9] = 17                                         // UDP
        richiesta.ipDestinazione.copyInto(r, 12)          // da: il server DNS finto
        richiesta.ipOrigine.copyInto(r, 16)               // a: chi ha chiesto
        val somma = checksum(r, 0, 20)
        r[10] = (somma shr 8).toByte()
        r[11] = somma.toByte()
        r[20] = (richiesta.portaDestinazione shr 8).toByte()
        r[21] = richiesta.portaDestinazione.toByte()
        r[22] = (richiesta.portaOrigine shr 8).toByte()
        r[23] = richiesta.portaOrigine.toByte()
        r[24] = (lunghezzaUdp shr 8).toByte()
        r[25] = lunghezzaUdp.toByte()
        // checksum UDP a 0: ammesso su IPv4
        dati.copyInto(r, 28)
        return r
    }

    fun checksum(b: ByteArray, inizio: Int, lunghezza: Int): Int {
        var somma = 0
        var i = inizio
        val fine = inizio + lunghezza
        while (i + 1 < fine) {
            somma += u16(b, i)
            i += 2
        }
        if (i < fine) somma += u8(b, i) shl 8
        while ((somma shr 16) != 0) somma = (somma and 0xFFFF) + (somma shr 16)
        return somma.inv() and 0xFFFF
    }
}
