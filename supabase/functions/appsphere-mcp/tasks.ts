// L'elenco dei task per il comando `tasks_elenco`. Funzioni pure: i dati arrivano da fuori.
// ⚠️ Gemella di recapTasks() in index.html: le date di Tasks si TAGLIANO e non si convertono
// (tasks.html le scrive già in ora locale), i singoli stanno su start_date, gli altri sulla
// prossima occorrenza, e nascosto_fino toglie un task dagli scaduti fino a quel giorno.

export const COLONNE = 'id,title,description,type,categories,priority_id,start_date,next_occurrence_date,nascosto_fino'

export type Task = {
  id: string; title: string; description: string | null; type: string
  categories: string[] | null; priority_id: string | null
  start_date: string | null; next_occurrence_date: string | null; nascosto_fino: string | null
}
type Voce = {
  id: string; titolo: string; tipo: string; data?: string; ora?: string
  descrizione?: string; categorie?: string[]; priorita?: string
}

export function oggiRoma(adesso = new Date()): string {
  return adesso.toLocaleDateString('sv-SE', { timeZone: 'Europe/Rome' })
}

export function piuGiorni(giorno: string, n: number): string {
  const d = new Date(giorno + 'T12:00:00Z')
  d.setUTCDate(d.getUTCDate() + n)
  return d.toISOString().slice(0, 10)
}

// Il giorno e l'ora in cui cade un task, tagliati dalla data com'è scritta.
export function giornoDi(t: Task): { giorno: string; ora: string } {
  const quando = String((t.type === 'single' ? t.start_date : (t.next_occurrence_date || t.start_date)) || '')
  return { giorno: quando.slice(0, 10), ora: quando.slice(11, 16) }
}

export function elenco(
  tasks: Task[], oggi: string, giorni: number,
  categorie: Map<string, string>, priorita: Map<string, string>,
) {
  const fine = piuGiorni(oggi, giorni)
  const scaduti: Voce[] = [], perOggi: Voce[] = [], prossimi: Voce[] = [], liberi: Voce[] = []
  let nascosti = 0

  for (const t of tasks) {
    const v: Voce = { id: t.id, titolo: t.title, tipo: t.type }
    if (t.description) v.descrizione = t.description
    const cat = (t.categories ?? []).map(c => categorie.get(c)).filter((c): c is string => !!c)
    if (cat.length) v.categorie = cat
    const pri = t.priority_id && priorita.get(t.priority_id)
    if (pri) v.priorita = pri

    if (t.type === 'free_repeat') { liberi.push(v); continue }

    const { giorno, ora } = giornoDi(t)
    if (!giorno || giorno > fine) continue
    v.data = giorno
    if (ora && ora !== '00:00') v.ora = ora

    if (giorno > oggi) prossimi.push(v)
    else if (giorno === oggi) perOggi.push(v)
    else if (t.nascosto_fino && t.nascosto_fino.slice(0, 10) >= oggi) nascosti++
    else scaduti.push(v)
  }

  const chiave = (v: Voce) => `${v.data ?? ''} ${v.ora ?? ''} ${v.titolo}`
  for (const g of [scaduti, perOggi, prossimi, liberi]) g.sort((a, b) => chiave(a).localeCompare(chiave(b)))
  return { oggi, prossimi_fino_al: fine, scaduti, oggi_da_fare: perOggi, prossimi, a_libera_ripetizione: liberi, scaduti_nascosti: nascosti }
}
