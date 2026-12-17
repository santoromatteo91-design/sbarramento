package com.example.sbarramento

object Domini {
    /** "https://www.YouTube.com/watch?v=1" -> "youtube.com"; null se non è un dominio valido. */
    fun normalizza(testo: String): String? {
        var t = testo.trim().lowercase()
        if (t.isEmpty()) return null
        t = t.substringAfter("://")
        t = t.substringBefore('/').substringBefore('?').substringBefore('#').substringBefore(':')
        t = t.removePrefix("www.").trim('.')
        if (!t.contains('.')) return null
        val valido = t.all { (it in 'a'..'z') || (it in '0'..'9') || it == '.' || it == '-' }
        return if (valido) t else null
    }

    fun elenco(testo: String): List<String> =
        testo.split(',', ';', ' ', '\n').mapNotNull { normalizza(it) }.distinct()

    /** Vero se il nome richiesto coincide con un dominio bloccato o ne è un sottodominio. */
    fun inElenco(nome: String, bloccati: Set<String>): Boolean {
        val n = nome.lowercase().trimEnd('.')
        return bloccati.any { n == it || n.endsWith(".$it") }
    }
}
