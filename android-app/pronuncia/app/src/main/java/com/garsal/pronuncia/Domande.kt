package com.garsal.pronuncia

/** Una domanda del parlato libero. `id` finisce nello storico: non si cambia. */
data class Domanda(val id: String, val livello: String, val testo: String, val it: String)

/**
 * Le domande di «🗣️ Parlato libero» (v1.40.0), dieci per livello. L'id è
 * `q-<livello>-<posizione>`: ⚠️ le nuove si aggiungono in fondo al loro livello.
 */
object Domande {
    const val TEMA = "parlato"

    private val TESTI: Map<String, List<Pair<String, String>>> = linkedMapOf(
        "A1" to listOf(
            "What do you usually have for breakfast?" to "Cosa mangi di solito a colazione?",
            "Can you describe your home?" to "Puoi descrivere la tua casa?",
            "What do you do at the weekend?" to "Cosa fai nel fine settimana?",
            "What is your favourite food, and why?" to "Qual è il tuo cibo preferito, e perché?",
            "What is the weather like today?" to "Che tempo fa oggi?",
            "What time do you get up, and what do you do next?" to "A che ora ti alzi, e cosa fai dopo?",
            "What can you see around you right now?" to "Cosa vedi intorno a te in questo momento?",
            "What do you like doing in the evening?" to "Cosa ti piace fare la sera?",
            "What clothes are you wearing today?" to "Che vestiti indossi oggi?",
            "Which season do you like best?" to "Quale stagione preferisci?",
        ),
        "A2" to listOf(
            "What did you do yesterday?" to "Cosa hai fatto ieri?",
            "Tell me about your last holiday." to "Raccontami la tua ultima vacanza.",
            "How do you cook your favourite dish?" to "Come cucini il tuo piatto preferito?",
            "What are your plans for next week?" to "Che programmi hai per la prossima settimana?",
            "Describe a friend you have known for a long time." to "Descrivi un amico che conosci da tanto.",
            "How do you travel around your city?" to "Come ti sposti nella tua città?",
            "What was the last film you enjoyed?" to "Qual è l'ultimo film che ti è piaciuto?",
            "What do you do to stay healthy?" to "Cosa fai per restare in salute?",
            "Tell me about a present you really liked." to "Raccontami di un regalo che ti è piaciuto molto.",
            "What is your town famous for?" to "Per cosa è famosa la tua città?",
        ),
        "B1" to listOf(
            "Tell me about a journey that did not go as planned." to "Raccontami di un viaggio che non è andato come previsto.",
            "What do you like and dislike about your job?" to "Cosa ti piace e cosa no del tuo lavoro?",
            "How has your life changed in the last ten years?" to "Com'è cambiata la tua vita negli ultimi dieci anni?",
            "What advice would you give to someone visiting Italy?" to "Che consigli daresti a chi visita l'Italia?",
            "Do you prefer living in the city or in the countryside, and why?" to "Preferisci vivere in città o in campagna, e perché?",
            "Describe a book or a series you would recommend." to "Descrivi un libro o una serie che consiglieresti.",
            "What would you do with a month off work?" to "Cosa faresti con un mese libero dal lavoro?",
            "Tell me about something you learned to do recently." to "Raccontami qualcosa che hai imparato a fare di recente.",
            "How do you use your phone during the day?" to "Come usi il telefono durante la giornata?",
            "What makes a good colleague?" to "Cosa rende bravo un collega?",
        ),
        "B2" to listOf(
            "Is working from home better than working in an office?" to "Lavorare da casa è meglio che in ufficio?",
            "How do you think artificial intelligence will change everyday life?" to "Come cambierà la vita di tutti i giorni l'intelligenza artificiale?",
            "What is the most difficult decision you have made at work?" to "Qual è la decisione più difficile che hai preso al lavoro?",
            "Should city centres be closed to cars?" to "I centri delle città andrebbero chiusi alle auto?",
            "What historical period would you like to visit, and why?" to "Quale periodo storico vorresti visitare, e perché?",
            "How would you persuade someone to learn a new language?" to "Come convinceresti qualcuno a imparare una lingua nuova?",
            "Is it better to save money or to spend it on experiences?" to "È meglio risparmiare o spendere in esperienze?",
            "What should schools teach that they do not teach today?" to "Cosa dovrebbe insegnare la scuola che oggi non insegna?",
            "Describe a disagreement you managed to solve." to "Descrivi un disaccordo che sei riuscito a risolvere.",
            "What would your ideal retirement look like?" to "Come sarebbe la tua pensione ideale?",
        ),
    )

    val tutte: List<Domanda> = TESTI.flatMap { (l, d) ->
        d.mapIndexed { i, (t, it) -> Domanda("q-${l.lowercase()}-%02d".format(i + 1), l, t, it) }
    }

    /** Una a caso del livello (`null` = tutti), diversa da [esclusa] se si può. */
    fun aCaso(livello: String?, esclusa: String? = null): Domanda {
        val l = tutte.filter { livello == null || it.livello == livello }.ifEmpty { tutte }
        return l.filter { it.id != esclusa }.randomOrNull() ?: l.random()
    }
}
