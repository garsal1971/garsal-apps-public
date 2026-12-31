package com.garsal.pronuncia

/** Un tentativo passato, quel che serve al ripasso. */
data class Passato(
    val fraseId: String, val pronuncia: Double, val quando: Long,
    /** v1.40.0: tutti i controlli superati, non solo il voto (`Ripasso.superata`);
     *  `null` = non si sa, e vale il solo voto. */
    val superata: Boolean? = null,
)

/**
 * Un elemento della sessione. [recente] è la media degli ultimi due voti
 * (`null` = mai fatto); [suono] è il fonema debole per cui è stato scelto,
 * se è stato scelto per quello.
 */
data class Scelta(val frase: Frase, val recente: Double?, val suono: String? = null)

/**
 * Il ripasso (v1.33.0): quali elementi già fatti tornano in una sessione, e
 * quando. Sostituisce il «voto più basso mai preso» della v1.22.0, con cui una
 * frase sbagliata una volta tornava in cima per sempre, anche detta bene dieci
 * volte dopo.
 *
 * - conta **come va adesso**: la media degli ultimi due tentativi ([Stato.recente]);
 * - una frase riuscita non torna subito: dopo 1 riuscita di fila aspetta un
 *   giorno, dopo 2 tre, dopo 3 sette, da 4 in su quattordici ([INTERVALLI]).
 *   Un tentativo sotto soglia azzera la fila, e la frase è di nuovo da fare;
 * - metà sessione sono elementi **mai fatti**, e fra quelli fino a metà si
 *   pescano fra i più adatti ai suoni deboli (`ProfiloSuoni`).
 *
 * Se le scadute non bastano si completa con le mai fatte, e solo in mancanza
 * d'altro con quelle ancora in attesa (dalla più vecchia): la sessione resta di N.
 *
 * ⚠️ Nessuna tabella, come prima: tutto dallo storico, e cancellandolo si azzera.
 * ⚠️ v1.40.0: «riuscita» è lo stesso giudizio del «Good» — voto, parola e suono
 * peggiore con le soglie di ADESSO ([superata]) — e non più il solo voto. Prima
 * una frase bocciata per un suono («Try again» con 85) risultava riuscita e
 * spariva per un giorno. Il prezzo, scelto: cambiando le soglie cambia anche
 * cosa è scaduto. Restano fuori il ritmo, che nello storico non c'è, e i suoni
 * dei tentativi di prima della v1.33.0, che non li hanno.
 * ⚠️ File senza Android di proposito: si prova coi test (`RipassoTest`).
 */
object Ripasso {
    /** Giorni d'attesa dopo 1, 2, 3, 4+ riuscite di fila. */
    val INTERVALLI = listOf(1, 3, 7, 14)
    private const val ORA = 60 * 60 * 1000L
    private const val GIORNO = 24 * ORA
    /** Chi si esercita la sera e poi il pomeriggio dopo ha fatto «un giorno»:
     *  l'intervallo si accorcia di qualche ora. */
    private const val TOLLERANZA = 6 * ORA

    data class Stato(val recente: Double, val diFila: Int, val ultimo: Long)

    /** [tentativi]: quelli di UNA frase, dal più recente; almeno uno. */
    fun stato(tentativi: List<Passato>, soglia: Double): Stato = Stato(
        recente = tentativi.take(2).map { it.pronuncia }.average(),
        diFila = tentativi.takeWhile { it.superata ?: (it.pronuncia >= soglia) }.size,
        ultimo = tentativi.first().quando,
    )

    /** Una parola di un tentativo salvato, quel che serve a rigiudicarlo. */
    data class ParolaPassata(val accuratezza: Double, val errore: String, val fonemi: String?)

    /** Il «Good» del `Giudizio` rifatto su un tentativo dello storico
     *  (`null` = controllo spento). */
    fun superata(voto: Double, parole: List<ParolaPassata>, soglia: Double, sogliaParola: Int?, sogliaSuono: Int?): Boolean {
        if (voto < soglia) return false
        val nella = parole.filter { it.errore != "Insertion" }
        val dette = nella.filter { it.errore != "Omission" }
        if (sogliaParola != null && (nella.size != dette.size || dette.any { it.accuratezza < sogliaParola })) return false
        if (sogliaSuono != null && dette.any { p ->
                p.fonemi != null && ProfiloSuoni.decodifica(p.fonemi).any { it.second < sogliaSuono }
            }) return false
        return true
    }

    fun giorni(diFila: Int): Int = if (diFila <= 0) 0 else INTERVALLI[minOf(diFila, INTERVALLI.size) - 1]

    fun scaduta(s: Stato, ora: Long): Boolean {
        val g = giorni(s.diFila)
        return g == 0 || ora - s.ultimo >= g * GIORNO - TOLLERANZA
    }

    /**
     * Gli [n] elementi di una sessione, alternati nuova / già fatta.
     * [storia] in qualunque ordine; [deboli] i fonemi da curare, dal peggiore;
     * [contiene] dice se un elemento contiene un fonema; [mescola] è il caso
     * (i test ne passano uno fermo).
     */
    fun componi(
        catalogo: List<Frase>, storia: List<Passato>, n: Int, ora: Long, soglia: Double,
        deboli: List<String> = emptyList(),
        contiene: (Frase, String) -> Boolean = { _, _ -> false },
        mescola: (List<Frase>) -> List<Frase> = { it.shuffled() },
    ): List<Scelta> {
        if (n <= 0) return emptyList()
        val stati = storia.groupBy { it.fraseId }
            .mapValues { (_, l) -> stato(l.sortedByDescending { it.quando }, soglia) }
        val mai = mescola(catalogo.filter { it.id !in stati })
        val (scadute, inAttesa) = catalogo.filter { it.id in stati }.partition { scaduta(stati.getValue(it.id), ora) }

        var quanteScadute = minOf(n / 2, scadute.size)
        val quanteNuove = minOf(n - quanteScadute, mai.size)
        quanteScadute = minOf(n - quanteNuove, scadute.size)
        val quanteInAttesa = minOf(n - quanteNuove - quanteScadute, inAttesa.size)

        // Le nuove: fino a metà scelte per un suono debole, il resto a caso.
        val mirate = if (deboli.isEmpty()) emptyList() else mai
            .mapNotNull { f -> deboli.firstOrNull { d -> contiene(f, d) }?.let { Scelta(f, null, it) } }
            .take((quanteNuove + 1) / 2)
        val giaPrese = mirate.map { it.frase.id }.toSet()
        val nuove = mirate + mai.filter { it.id !in giaPrese }.take(quanteNuove - mirate.size).map { Scelta(it, null) }

        val vecchie = (scadute.sortedBy { stati.getValue(it.id).recente }.take(quanteScadute) +
            inAttesa.sortedBy { stati.getValue(it.id).ultimo }.take(quanteInAttesa))
            .map { Scelta(it, stati.getValue(it.id).recente) }

        // Alternate, una nuova e una già fatta: le difficili non tutte in fila.
        return (0 until maxOf(nuove.size, vecchie.size)).flatMap { i -> listOfNotNull(nuove.getOrNull(i), vecchie.getOrNull(i)) }
    }

    /**
     * La sessione «🎯 I miei suoni deboli» (v1.40.0): solo elementi che
     * contengono uno dei [suoni], a turno fra i suoni e, per ciascuno, a turno
     * fra le coppie simili ([coppie]) e il [catalogo].
     *
     * Dentro ogni gruppo vengono prima le scadute dalla peggiore, poi le mai
     * fatte a caso, e in fondo quelle ancora in attesa: chi è riuscito aspetta
     * il suo intervallo anche qui, finché c'è altro da fare.
     */
    fun componiSuoni(
        catalogo: List<Frase>, coppie: (String) -> List<Frase>, storia: List<Passato>, n: Int, ora: Long,
        soglia: Double, suoni: List<String>, contiene: (Frase, String) -> Boolean,
        mescola: (List<Frase>) -> List<Frase> = { it.shuffled() },
    ): List<Scelta> {
        if (n <= 0 || suoni.isEmpty()) return emptyList()
        val stati = storia.groupBy { it.fraseId }
            .mapValues { (_, l) -> stato(l.sortedByDescending { it.quando }, soglia) }
        val inAttesa = { f: Frase -> stati[f.id]?.let { !scaduta(it, ora) } ?: false }
        fun ordina(l: List<Frase>): List<Frase> {
            val (fatte, mai) = l.partition { it.id in stati }
            return fatte.sortedBy { stati.getValue(it.id).recente } + mescola(mai)
        }
        // Prima le coppie di ogni suono, poi il catalogo di ogni suono, e da capo.
        val gruppi = suoni.map { it to coppie(it) } + suoni.map { s -> s to catalogo.filter { contiene(it, s) } }
        val scelte = LinkedHashMap<String, Scelta>()
        fun pesca(giro: List<Pair<String, ArrayDeque<Frase>>>) {
            while (scelte.size < n && giro.any { it.second.isNotEmpty() }) for ((s, coda) in giro) {
                if (scelte.size >= n) return
                while (coda.isNotEmpty()) {
                    val f = coda.removeFirst()
                    if (f.id in scelte) continue
                    scelte[f.id] = Scelta(f, stati[f.id]?.recente, s)
                    break
                }
            }
        }
        pesca(gruppi.map { (s, l) -> s to ArrayDeque(ordina(l.filterNot(inAttesa))) })
        // ⚠️ Quelle in attesa solo quando TUTTI i gruppi sono esauriti, non in
        // coda al loro: o un gruppo piccolo le riproporrebbe prima del nuovo altrui.
        pesca(gruppi.map { (s, l) -> s to ArrayDeque(l.filter(inAttesa).sortedBy { stati.getValue(it.id).ultimo }) })
        return scelte.values.toList()
    }
}
