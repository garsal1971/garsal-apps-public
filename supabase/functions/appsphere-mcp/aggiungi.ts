// Il comando `task_aggiungi`: controlla la richiesta e prepara le righe. Funzioni pure.
// ⚠️ Gemella del ramo «singolo» di saveTask() e di syncNotificationRules() in tasks.html:
// stessi campi, stessi punti di partenza del form, una riga di regola per canale.
// ⚠️ Quel che non si riconosce (categoria, priorità, anticipo) è un ERRORE che elenca le voci
// buone: non si crea niente di nuovo e non si salta niente in silenzio.

export class ErroreParametri extends Error {}

export type Voce = { id: string; name: string }
export type Preset = { int_id: number; label: string; offset_minutes: number }
export type Richiesta = {
  titolo: string; descrizione: string | null; data: string; ora: string | null
  categorie: string[]; priorita: string | null; canali: string[]; anticipi: number[]
}

const CANALI: Record<string, string> = { telegram: 'telegram', telefono: 'android', browser: 'browser', smart_block: 'smart_block' }
const CAMPI = ['titolo', 'descrizione', 'data', 'ora', 'categorie', 'priorita', 'promemoria']

export const SCHEMA = {
  type: 'object',
  properties: {
    titolo: { type: 'string', minLength: 1, maxLength: 200 },
    descrizione: { type: 'string', maxLength: 4000 },
    data: { type: 'string', description: 'Il giorno, AAAA-MM-GG.' },
    ora: { type: 'string', description: 'HH:MM, ora italiana. Senza, il task vale per tutto il giorno. Obbligatoria coi promemoria.' },
    categorie: { type: 'array', items: { type: 'string' }, maxItems: 5, description: 'Nomi di categorie che esistono già. Se il nome è sbagliato la risposta le elenca.' },
    priorita: { type: 'string', description: 'Nome della priorità, per esempio Urgente, Alta, Media, Bassa.' },
    promemoria: {
      type: 'object',
      description: 'Solo se Salvatore li ha chiesti.',
      properties: {
        canali: { type: 'array', items: { type: 'string', enum: Object.keys(CANALI) }, minItems: 1, description: 'smart_block blocca lo schermo del telefono all\'ora del task e non usa gli anticipi.' },
        anticipi_minuti: { type: 'array', items: { type: 'integer' }, description: 'Quanto prima avvisare, in minuti: 1, 5, 10, 15, 30, 60, 120, 240, 480, 1440 (1 giorno), 2880, 4320, 10080, 20160. Valgono per telegram, telefono e browser. «All\'ora esatta» non c\'è: il più vicino è 1.' },
      },
      required: ['canali'],
      additionalProperties: false,
    },
  },
  required: ['titolo', 'data'],
  additionalProperties: false,
}

function testo(v: unknown, nome: string, max: number): string {
  if (typeof v !== 'string') throw new ErroreParametri(`\`${nome}\` dev'essere un testo.`)
  const t = v.trim()
  if (t.length > max) throw new ErroreParametri(`\`${nome}\` è troppo lungo (al più ${max} caratteri).`)
  return t
}

function elencoDi<T>(v: unknown, nome: string, buono: (x: unknown) => x is T): T[] {
  if (v === undefined || v === null) return []
  if (!Array.isArray(v) || !v.every(buono)) throw new ErroreParametri(`\`${nome}\` non è un elenco valido.`)
  return [...new Set(v)]
}

export const ORA = /^([01]\d|2[0-3]):[0-5]\d$/

export function dataVera(g: string): boolean {
  if (!/^\d{4}-\d{2}-\d{2}$/.test(g)) return false
  const d = new Date(g + 'T12:00:00Z')
  return !isNaN(d.getTime()) && d.toISOString().slice(0, 10) === g
}

// `adesso` è «AAAA-MM-GG HH:MM» in ora di Roma.
export function controlla(args: Record<string, unknown>, adesso: string): Richiesta {
  const estraneo = Object.keys(args).find(k => !CAMPI.includes(k))
  if (estraneo) throw new ErroreParametri(`Campo non previsto: ${estraneo}.`)

  const titolo = testo(args.titolo, 'titolo', 200)
  if (!titolo) throw new ErroreParametri('Il titolo è vuoto.')
  const descrizione = args.descrizione == null ? null : testo(args.descrizione, 'descrizione', 4000) || null
  const data = testo(args.data, 'data', 10)
  if (!dataVera(data)) throw new ErroreParametri('`data` dev\'essere un giorno vero, scritto AAAA-MM-GG.')
  const ora = args.ora == null ? null : testo(args.ora, 'ora', 5)
  if (ora !== null && !ORA.test(ora)) throw new ErroreParametri('`ora` dev\'essere scritta HH:MM.')
  if (data < adesso.slice(0, 10) || (ora && `${data} ${ora}` <= adesso))
    throw new ErroreParametri(`Quel momento è già passato (adesso sono le ${adesso.slice(11)} del ${adesso.slice(0, 10)}).`)

  const stringa = (x: unknown): x is string => typeof x === 'string'
  const intero = (x: unknown): x is number => Number.isInteger(x)
  const categorie = elencoDi(args.categorie, 'categorie', stringa)
  const priorita = args.priorita == null ? null : testo(args.priorita, 'priorita', 100) || null

  let canali: string[] = [], anticipi: number[] = []
  if (args.promemoria != null) {
    const p = args.promemoria as Record<string, unknown>
    if (typeof p !== 'object' || Array.isArray(p)) throw new ErroreParametri('`promemoria` non è valido.')
    canali = elencoDi(p.canali, 'promemoria.canali', stringa)
    anticipi = elencoDi(p.anticipi_minuti, 'promemoria.anticipi_minuti', intero)
    const ignoto = canali.find(c => !Object.hasOwn(CANALI, c))
    if (ignoto) throw new ErroreParametri(`Canale sconosciuto: ${ignoto}. Ci sono: ${Object.keys(CANALI).join(', ')}.`)
    if (!canali.length) throw new ErroreParametri('Nei promemoria manca il canale.')
    if (!ora) throw new ErroreParametri('Per i promemoria serve anche l\'ora del task.')
    if (canali.some(c => c !== 'smart_block') && !anticipi.length)
      throw new ErroreParametri('Per telegram, telefono e browser serve almeno un anticipo in `anticipi_minuti`.')
  }
  return { titolo, descrizione, data, ora, categorie, priorita, canali, anticipi }
}

export function trova(nome: string, voci: Voce[], cosa: string): Voce {
  const piatto = (s: string) => s.trim().toLowerCase()
  const v = voci.find(x => piatto(x.name) === piatto(nome))
  if (!v) throw new ErroreParametri(`${cosa} «${nome}» non esiste. Ci sono: ${voci.map(x => x.name).join(', ')}.`)
  return v
}

export function trovaPreset(anticipi: number[], preset: Preset[]): Preset[] {
  return anticipi.map(m => {
    const p = preset.find(x => x.offset_minutes === m)
    if (!p) throw new ErroreParametri(`Un anticipo di ${m} minuti non c'è. Ci sono: `
      + preset.map(x => `${x.offset_minutes} (${x.label})`).join(', ') + '.')
    return p
  })
}

// La data va senza fuso: il database sta su Europe/Rome e la legge come ora italiana.
export function rigaTask(r: Richiesta, categorie: Voce[], priorita: Voce | null) {
  const quando = `${r.data}T${r.ora ?? '00:00'}:00`
  return {
    title: r.titolo, description: r.descrizione, type: 'single',
    categories: categorie.map(c => c.id), priority_id: priorita?.id ?? null,
    start_date: quando, next_occurrence_date: quando,
    success_points: 10, failure_points: -5, skip_points: 0, late_points: -3,
    riservato: false, show_in_panoramica: true, status: 'started', default_category_id: null,
  }
}

export function righeRegole(r: Richiesta, taskId: string, utente: string, scadenza: string, preset: Preset[]) {
  return r.canali.map(c => {
    const canale = CANALI[c]
    const presets: Record<string, unknown> = { reminders: canale === 'smart_block' ? [] : preset.map(p => p.int_id), due_at: scadenza }
    if (canale === 'telegram') presets.telegram_complete_button = true
    return {
      user_id: utente, app: 'tasks', entity_id: taskId, entity_type: 'task', entity_title: r.titolo,
      reminder_presets: presets, notification_spec: {}, channel: canale, enabled: true,
    }
  })
}

// Quali anticipi cadono già nel passato: quegli avvisi non partiranno.
export function giaPassati(scadenza: string, preset: Preset[], adesso = Date.now()): string[] {
  const fine = new Date(scadenza).getTime()
  return preset.filter(p => fine - p.offset_minutes * 60000 <= adesso).map(p => p.label)
}
