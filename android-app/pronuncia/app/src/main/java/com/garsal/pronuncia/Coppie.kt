package com.garsal.pronuncia

/**
 * Le coppie minime (v1.40.0): due parole uguali tranne un suono, da dire una
 * dopo l'altra — «ship or sheep». Sono la parte dell'allenamento sui suoni
 * deboli che il catalogo non ha: lì una parola si confonde con un'altra VERA,
 * e la differenza si sente.
 *
 * ⚠️ Si dicono con «or» in mezzo e non con una virgola: `Ascolto` chiude la
 * voce dopo mezzo secondo di silenzio, e una pausa fra le due farebbe contare
 * la seconda come saltata.
 * ⚠️ Gli `id` (`m-<suono>-NN`) finiscono nello storico: come quelli delle frasi
 * non si cambiano e non si riusano — le coppie nuove si aggiungono IN FONDO
 * alla loro lista, perché il numero è la posizione.
 * ⚠️ Stanno qui, traduzione compresa, e non in `pr_traduzioni`.
 */
object Coppie {
    const val TEMA = "coppie"

    private class Gruppo(val chiave: String, val suoni: Set<String>, vararg val coppie: Triple<String, String, String>)

    private fun c(a: String, b: String, it: String) = Triple(a, b, it)

    private val GRUPPI = listOf(
        Gruppo("i", setOf("ɪ", "i"),
            c("ship", "sheep", "nave o pecora"), c("live", "leave", "vivere o partire"), c("fill", "feel", "riempire o sentire"),
            c("sit", "seat", "sedersi o sedile"), c("chip", "cheap", "patatina o economico"), c("bin", "bean", "bidone o fagiolo")),
        Gruppo("th", setOf("θ"),
            c("think", "sink", "pensare o affondare"), c("three", "tree", "tre o albero"), c("thin", "tin", "sottile o lattina"),
            c("mouth", "mouse", "bocca o topo"), c("path", "pass", "sentiero o passare"), c("thirst", "first", "sete o primo")),
        Gruppo("dh", setOf("ð"),
            c("they", "day", "loro o giorno"), c("then", "den", "poi o tana"), c("those", "doze", "quelli o sonnecchiare"),
            c("breathe", "breeze", "respirare o brezza"), c("there", "dare", "là o osare")),
        Gruppo("h", setOf("h"),
            c("hill", "ill", "collina o malato"), c("heat", "eat", "calore o mangiare"), c("hair", "air", "capelli o aria"),
            c("hold", "old", "tenere o vecchio"), c("hand", "and", "mano o «e»")),
        Gruppo("ae", setOf("æ", "e", "ɛ"),
            c("bad", "bed", "cattivo o letto"), c("man", "men", "uomo o uomini"), c("sad", "said", "triste o disse"),
            c("pan", "pen", "padella o penna"), c("sand", "send", "sabbia o spedire")),
        Gruppo("ah", setOf("ʌ"),
            c("cut", "cat", "tagliare o gatto"), c("cup", "cap", "tazza o berretto"), c("run", "ran", "correre o corse"),
            c("luck", "lock", "fortuna o serratura"), c("hut", "heart", "capanna o cuore")),
        Gruppo("u", setOf("ʊ", "u"),
            c("pull", "pool", "tirare o piscina"), c("full", "fool", "pieno o sciocco"), c("look", "Luke", "guardare o Luca")),
        Gruppo("o", setOf("ɔ", "ɒ", "əʊ", "oʊ", "o"),
            c("not", "note", "non o nota"), c("cost", "coast", "costo o costa"), c("walk", "woke", "camminare o si svegliò"),
            c("bought", "boat", "comprato o barca"), c("shot", "short", "sparo o corto")),
        Gruppo("er", setOf("ɜ", "ɝ"),
            c("bird", "bed", "uccello o letto"), c("work", "walk", "lavorare o camminare"), c("shirt", "short", "camicia o corto"),
            c("fur", "far", "pelliccia o lontano")),
        Gruppo("aa", setOf("ɑ"),
            c("heart", "hat", "cuore o cappello"), c("cart", "cat", "carrello o gatto"), c("barn", "ban", "fienile o divieto")),
        Gruppo("vw", setOf("v", "w"),
            c("vest", "west", "canottiera o ovest"), c("vine", "wine", "vite o vino"), c("vet", "wet", "veterinario o bagnato"),
            c("veil", "whale", "velo o balena")),
        Gruppo("ng", setOf("ŋ"),
            c("thing", "thin", "cosa o sottile"), c("sing", "sin", "cantare o peccato"), c("wing", "win", "ala o vincere")),
        Gruppo("z", setOf("z"),
            c("eyes", "ice", "occhi o ghiaccio"), c("price", "prize", "prezzo o premio"), c("peas", "peace", "piselli o pace")),
        Gruppo("sh", setOf("ʃ", "tʃ"),
            c("ship", "chip", "nave o patatina"), c("wash", "watch", "lavare o orologio"), c("share", "chair", "condividere o sedia")),
        Gruppo("r", setOf("r", "ɹ"),
            c("right", "light", "giusto o luce"), c("road", "load", "strada o carico"), c("wrong", "long", "sbagliato o lungo")),
        Gruppo("ei", setOf("eɪ"),
            c("late", "let", "tardi o lasciare"), c("paper", "pepper", "carta o pepe"), c("main", "men", "principale o uomini")),
    )

    /** Le coppie che allenano [suono]. [parola]: valgono le soglie delle parole
     *  singole, cioè quelle della scheda da cui si parte. */
    fun per(suono: String, parola: Boolean): List<Frase> = GRUPPI
        .filter { suono in it.suoni }
        .flatMap { g -> g.coppie.mapIndexed { i, (a, b, _) -> Frase(id(g, i), Corso.LIVELLO, TEMA, "$a or $b", parola) } }

    private fun id(g: Gruppo, i: Int) = "m-${g.chiave}-%02d".format(i + 1)

    val traduzioni: Map<String, String> by lazy {
        GRUPPI.flatMap { g -> g.coppie.mapIndexed { i, (_, _, it) -> id(g, i) to it } }.toMap()
    }
}
