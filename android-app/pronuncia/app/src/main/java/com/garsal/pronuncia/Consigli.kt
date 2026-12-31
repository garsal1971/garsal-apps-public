package com.garsal.pronuncia

/**
 * Come si fa un suono inglese, detto a un italiano (v1.40.0): una frase breve,
 * da leggere sotto il difetto e da sentire a mani libere. Fino alla v1.39.1
 * l'app diceva QUALE suono era sbagliato («ti acca») e non come correggerlo.
 *
 * ⚠️ Solo i suoni in cui un italiano inciampa davvero: per gli altri torna
 * `null` e non si dice niente. ⚠️ Le frasi le legge anche la voce italiana:
 * niente simboli IPA né parole inglesi, che lei storpierebbe.
 * ⚠️ File senza Android: si prova coi test.
 */
object Consigli {
    private val PER_SUONO: Map<String, String> = mapOf(
        "θ" to "Punta della lingua fra i denti, e soffia senza voce. Non è una ti né una effe.",
        "ð" to "Punta della lingua fra i denti, con la voce: deve vibrare. Non è una di.",
        "h" to "Soffia aria dalla gola, come per appannare un vetro. Non saltarla.",
        "ŋ" to "Chiudi col fondo della lingua, come in fango, e non aggiungere la gi alla fine.",
        "ɹ" to "Lingua indietro, che non tocca niente. Non farla vibrare come la erre italiana.",
        "w" to "Parti con le labbra a bacio e aprile subito. Non è una vu.",
        "v" to "Denti sul labbro di sotto, e fai vibrare la voce.",
        "z" to "È una esse sonora, come in rosa: fai vibrare la voce.",
        "ʃ" to "Come sci in scena, con le labbra un po' in fuori.",
        "ʒ" to "Come sci in scena, ma con la voce che vibra.",
        "tʃ" to "Come la ci di ciao, decisa.",
        "dʒ" to "Come la gi di gioco, con la voce.",
        "p" to "All'inizio della parola aggiungi uno sbuffo d'aria.",
        "t" to "Punta della lingua dietro i denti, sul palato, con uno sbuffo d'aria.",
        "k" to "All'inizio della parola aggiungi uno sbuffo d'aria.",
        "d" to "Punta della lingua sul palato, non sui denti. In fondo alla parola non aggiungere una vocale.",
        "ɪ" to "È una i corta e rilassata, a metà fra la i e la e. Non tirare le labbra.",
        "i" to "È una i lunga: sorridi e tienila.",
        "ʊ" to "È una u corta e rilassata, con le labbra appena tonde.",
        "u" to "È una u lunga: labbra a bacio, e tienila.",
        "æ" to "Bocca larga, a metà fra la a e la e.",
        "ʌ" to "È una a corta e chiusa, con la bocca poco aperta.",
        "ɑ" to "È una a lunga e profonda: bocca aperta, lingua bassa.",
        "ɒ" to "È una o corta e aperta, con le labbra appena tonde.",
        "ɔ" to "È una o lunga, con le labbra tonde. Tienila.",
        "ɜ" to "Bocca a metà e lingua al centro: un suono lungo e neutro, fra la e e la o.",
        "ə" to "È una vocale debolissima: non pronunciarla come è scritta, quasi mangiala.",
        "eɪ" to "Sono due suoni: parti dalla e e scivola verso la i.",
        "aɪ" to "Sono due suoni: parti dalla a e scivola verso la i.",
        "ɔɪ" to "Sono due suoni: parti dalla o e scivola verso la i.",
        "əʊ" to "Sono due suoni: parti da una vocale neutra e scivola verso la u. Non è una o secca.",
        "aʊ" to "Sono due suoni: parti dalla a e scivola verso la u.",
        "ɪə" to "Parti dalla i corta e scivola verso un suono neutro.",
        "eə" to "È una e aperta e lunga.",
    )

    /** I nomi diversi che Azure dà allo stesso suono nei due accenti. */
    private val COME = mapOf("r" to "ɹ", "ɝ" to "ɜ", "oʊ" to "əʊ", "o" to "ɔ", "ɚ" to "ə")

    fun per(fonema: String): String? = Grafema.base(fonema).let { PER_SUONO[COME[it] ?: it] }
}
