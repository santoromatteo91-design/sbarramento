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

    private fun u32(b: ByteArray, i: Int): Long = (u16(b, i).toLong() shl 16) or u16(b, i + 2).toLong()

    /**
     * Se il pacchetto è TCP (su IPv4 o IPv6), costruisce la risposta "connessione rifiutata" (RST),
     * così il browser fallisce subito invece di restare in attesa. Per tutto il resto restituisce null.
     */
    fun rispostaRst(p: ByteArray): ByteArray? {
        if (p.isEmpty()) return null
        return when (u8(p, 0) shr 4) {
            4 -> rst4(p)
            6 -> rst6(p)
            else -> null
        }
    }

    /** Intestazione TCP (20 byte, checksum ancora a zero) del RST in risposta al segmento che inizia in "t". */
    private fun intestazioneRst(p: ByteArray, t: Int, dati: Int): ByteArray? {
        val flags = u8(p, t + 13)
        if ((flags and 0x04) != 0) return null            // a un RST non si risponde
        val seqIn = u32(p, t + 4)
        val ackIn = u32(p, t + 8)
        val h = ByteArray(20)
        p.copyInto(h, 0, t + 2, t + 4)                    // porta origine = porta destinazione originale
        p.copyInto(h, 2, t, t + 2)
        val seq: Long
        val ack: Long
        val bandiere: Int
        if ((flags and 0x10) != 0) {                      // il pacchetto aveva ACK
            seq = ackIn
            ack = 0L
            bandiere = 0x04                               // RST
        } else {
            seq = 0L
            val extra = (if ((flags and 0x02) != 0) 1 else 0) + (if ((flags and 0x01) != 0) 1 else 0)
            ack = (seqIn + dati + extra) and 0xFFFFFFFFL
            bandiere = 0x14                               // RST + ACK
        }
        for (k in 0..3) {
            h[4 + k] = (seq shr (24 - 8 * k)).toByte()
            h[8 + k] = (ack shr (24 - 8 * k)).toByte()
        }
        h[12] = 0x50.toByte()                             // intestazione TCP di 20 byte
        h[13] = bandiere.toByte()
        return h
    }

    private fun rst4(p: ByteArray): ByteArray? {
        if (p.size < 40) return null
        val ihl = (u8(p, 0) and 0x0F) * 4
        if (ihl < 20 || p.size < ihl + 20) return null
        if (u8(p, 9) != 6) return null                    // solo TCP
        val offset = (u8(p, ihl + 12) shr 4) * 4
        val totale = minOf(u16(p, 2), p.size)
        val tcp = intestazioneRst(p, ihl, maxOf(0, totale - ihl - offset)) ?: return null

        val r = ByteArray(40)
        r[0] = 0x45.toByte()
        r[3] = 40
        r[6] = 0x40.toByte()
        r[8] = 64
        r[9] = 6
        p.copyInto(r, 12, 16, 20)                         // da: la destinazione originale
        p.copyInto(r, 16, 12, 16)                         // a: chi ha scritto
        val sommaIp = checksum(r, 0, 20)
        r[10] = (sommaIp shr 8).toByte()
        r[11] = sommaIp.toByte()

        val finto = ByteArray(12 + 20)                    // pseudo-intestazione + TCP
        r.copyInto(finto, 0, 12, 20)
        finto[9] = 6
        finto[11] = 20
        tcp.copyInto(finto, 12)
        val somma = checksum(finto, 0, finto.size)
        tcp[16] = (somma shr 8).toByte()
        tcp[17] = somma.toByte()
        tcp.copyInto(r, 20)
        return r
    }

    private fun rst6(p: ByteArray): ByteArray? {
        if (p.size < 60) return null
        if (u8(p, 6) != 6) return null                    // subito TCP, senza intestazioni di estensione
        val offset = (u8(p, 40 + 12) shr 4) * 4
        val totale = minOf(40 + u16(p, 4), p.size)
        val tcp = intestazioneRst(p, 40, maxOf(0, totale - 40 - offset)) ?: return null

        val r = ByteArray(60)
        r[0] = 0x60.toByte()
        r[5] = 20                                         // lunghezza del contenuto
        r[6] = 6                                          // TCP
        r[7] = 64                                         // limite di salti
        p.copyInto(r, 8, 24, 40)                          // da: la destinazione originale
        p.copyInto(r, 24, 8, 24)                          // a: chi ha scritto

        val finto = ByteArray(40 + 20)                    // pseudo-intestazione IPv6 + TCP
        r.copyInto(finto, 0, 8, 40)
        finto[35] = 20
        finto[39] = 6
        tcp.copyInto(finto, 40)
        val somma = checksum(finto, 0, finto.size)
        tcp[16] = (somma shr 8).toByte()
        tcp[17] = somma.toByte()
        tcp.copyInto(r, 40)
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
