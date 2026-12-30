package com.garsal.home

/** Una cartella delle preferite: nella griglia occupa un posto, come un'app. */
data class Cartella(val id: String, val nome: String, val app: List<String>)

/**
 * Le preferite: [ordine] porta le chiavi delle app sciolte e gli id delle
 * cartelle, mescolati come si vedono nella griglia.
 *
 * Un'app sta in un posto solo, sciolta o in una cartella, e una cartella senza
 * più app sparisce: lo garantiscono le funzioni di qui, chi le usa non deve
 * pensarci.
 */
data class Preferite(val ordine: List<String> = emptyList(), val cartelle: List<Cartella> = emptyList()) {

    fun cartella(id: String) = cartelle.find { it.id == id }
    private fun cartellaDi(chiave: String) = cartelle.find { chiave in it.app }
    operator fun contains(chiave: String) = chiave in ordine || cartellaDi(chiave) != null

    fun aggiungi(chiave: String) = if (chiave in this) this else copy(ordine = ordine + chiave)

    fun togli(chiave: String) = staccata(chiave).senzaVuote()

    /** Vale anche per un'app che fra le preferite non c'era. */
    fun metti(chiave: String, id: String): Preferite {
        if (cartella(id) == null || cartellaDi(chiave)?.id == id) return this
        return staccata(chiave).cambia(id) { it.copy(app = it.app + chiave) }.senzaVuote()
    }

    /** La cartella nuova nasce al posto dell'app con cui la si crea, o in fondo. */
    fun nuova(chiave: String, id: String, nome: String): Preferite {
        val sciolta = estrai(chiave).aggiungi(chiave)
        return Preferite(
            sciolta.ordine.map { if (it == chiave) id else it },
            sciolta.cartelle + Cartella(id, nome, listOf(chiave)),
        )
    }

    /** Fuori dalla cartella ma ancora fra le preferite, subito dopo di lei. */
    fun estrai(chiave: String): Preferite {
        val id = cartellaDi(chiave)?.id ?: return this
        return staccata(chiave)
            .copy(ordine = ordine.flatMap { if (it == id) listOf(it, chiave) else listOf(it) })
            .senzaVuote()
    }

    /** Le sue app tornano sciolte, al posto che occupava lei. */
    fun sciogli(id: String): Preferite {
        val c = cartella(id) ?: return this
        return Preferite(ordine.flatMap { if (it == id) c.app else listOf(it) }, cartelle - c)
    }

    fun cambia(id: String, come: (Cartella) -> Cartella) =
        copy(cartelle = cartelle.map { if (it.id == id) come(it) else it })

    /** Scambia di posto due vicine, nella griglia o dentro la stessa cartella. */
    fun scambia(a: String, b: String): Preferite {
        fun List<String>.scambiate() =
            if (a in this && b in this) map { if (it == a) b else if (it == b) a else it } else this
        return Preferite(ordine.scambiate(), cartelle.map { it.copy(app = it.app.scambiate()) })
    }

    /** Dopo la lettura: una cartella rimasta senza posto si rimette in fondo, non si perde. */
    fun sistemate() = copy(ordine = ordine + cartelle.map { it.id }.filter { it !in ordine }).senzaVuote()

    private fun staccata(chiave: String) =
        Preferite(ordine - chiave, cartelle.map { it.copy(app = it.app - chiave) })

    private fun senzaVuote(): Preferite {
        val vuote = cartelle.filter { it.app.isEmpty() }
        return Preferite(ordine - vuote.map { it.id }.toSet(), cartelle - vuote.toSet())
    }
}

/** Quel che si vede in un posto della griglia: un'app, o una cartella con le sue. */
sealed interface VocePreferita {
    val chiave: String

    data class Singola(val app: AppInstallata) : VocePreferita {
        override val chiave get() = app.chiave
    }

    data class Gruppo(val cartella: Cartella, val app: List<AppInstallata>) : VocePreferita {
        override val chiave get() = cartella.id
    }
}
