// Il comando `task_azione`: cosa si può fare su un task che c'è già. Funzioni pure.
// ⚠️ Completa, salta e fallisci passano SOLO dalle RPC task_*: qui si controlla se l'azione è
// ammessa, la prossima occorrenza non si calcola mai. Quale azione su quale tipo è la regola
// dei pulsanti della Panoramica di tasks.html.
// ⚠️ `data` è la volta su cui si agisce, come la dice tasks_elenco: una richiesta ripetuta la
// trova già spostata e si ferma, invece di chiudere la volta dopo.

import { dataVera, ErroreParametri, ORA } from './aggiungi.ts'
import { giornoDi, piuGiorni, type Task } from './tasks.ts'

export const AZIONI = ['completa', 'salta', 'fallisci', 'sposta', 'nascondi', 'mostra'] as const
export type Azione = typeof AZIONI[number]
const CAMPI = ['id', 'azione', 'data', 'nuova_data', 'nuova_ora', 'giorni']

export const SCHEMA_AZIONE = {
  type: 'object',
  properties: {
    id: { type: 'string', description: 'L\'id del task, da tasks_elenco.' },
    azione: {
      type: 'string', enum: [...AZIONI],
      description: 'completa: fatto. salta: questa volta no, passa alla prossima (solo ricorrenti e a più date). '
        + 'fallisci: non fatto, con i punti di penalità; un task singolo si chiude per sempre. '
        + 'sposta: cambia giorno o ora di un task singolo, senza punti. '
        + 'nascondi: toglie uno scaduto dagli scaduti per qualche giorno, senza cambiare altro. mostra: lo rimette.',
    },
    data: { type: 'string', description: 'Il giorno attuale del task, AAAA-MM-GG, come in tasks_elenco. Obbligatorio, tranne per i task a libera ripetizione.' },
    nuova_data: { type: 'string', description: 'Solo per sposta: il nuovo giorno, AAAA-MM-GG.' },
    nuova_ora: { type: 'string', description: 'Solo per sposta: la nuova ora, HH:MM italiana. Senza, resta quella di prima.' },
    giorni: { type: 'integer', minimum: 1, maximum: 365, default: 7, description: 'Solo per nascondi: per quanti giorni, oggi compreso.' },
  },
  required: ['id', 'azione'],
  additionalProperties: false,
}

export type RichiestaAzione = { id: string; azione: Azione; data: string | null; nuovaData: string | null; nuovaOra: string | null; giorni: number }

export function controllaAzione(a: Record<string, unknown>): RichiestaAzione {
  const estraneo = Object.keys(a).find(k => !CAMPI.includes(k))
  if (estraneo) throw new ErroreParametri(`Campo non previsto: ${estraneo}.`)
  if (typeof a.id !== 'string' || !/^[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}$/i.test(a.id))
    throw new ErroreParametri('`id` non è valido: va preso da tasks_elenco.')
  if (!AZIONI.includes(a.azione as Azione)) throw new ErroreParametri(`Azione sconosciuta. Ci sono: ${AZIONI.join(', ')}.`)
  const azione = a.azione as Azione
  for (const c of ['data', 'nuova_data'])
    if (a[c] != null && !(typeof a[c] === 'string' && dataVera(a[c] as string)))
      throw new ErroreParametri(`\`${c}\` dev'essere un giorno vero, scritto AAAA-MM-GG.`)
  if (a.nuova_ora != null && !(typeof a.nuova_ora === 'string' && ORA.test(a.nuova_ora)))
    throw new ErroreParametri('`nuova_ora` dev\'essere scritta HH:MM.')
  if (azione === 'sposta' && !a.nuova_data) throw new ErroreParametri('Per spostare serve `nuova_data`.')
  if (azione !== 'sposta' && (a.nuova_data != null || a.nuova_ora != null))
    throw new ErroreParametri('`nuova_data` e `nuova_ora` valgono solo per sposta.')
  if (azione !== 'nascondi' && a.giorni != null) throw new ErroreParametri('`giorni` vale solo per nascondi.')
  const giorni = (a.giorni ?? 7) as number
  if (!Number.isInteger(giorni) || giorni < 1 || giorni > 365) throw new ErroreParametri('`giorni` dev\'essere un numero intero fra 1 e 365.')
  return {
    id: a.id, azione, data: (a.data ?? null) as string | null, giorni,
    nuovaData: (a.nuova_data ?? null) as string | null, nuovaOra: (a.nuova_ora ?? null) as string | null,
  }
}

// `adesso` è «AAAA-MM-GG HH:MM» in ora di Roma. Lancia se su quel task l'azione non si fa.
export function ammessa(r: RichiestaAzione, t: Task, adesso: string): void {
  const oggi = adesso.slice(0, 10)
  const no = (perche: string) => { throw new ErroreParametri(perche) }
  if (t.type !== 'free_repeat') {
    const g = giornoDi(t).giorno
    if (!r.data) no(`Manca \`data\`: il giorno attuale di «${t.title}» è ${g}.`)
    if (r.data !== g) no(`«${t.title}» adesso è al ${g || 'nessun giorno'}, non al ${r.data}: forse è già stato fatto. Non ho cambiato niente.`)
  }
  const visibilita = r.azione === 'nascondi' || r.azione === 'mostra'
  if (t.type === 'workflow' && !visibilita) no('Un workflow si chiude dai suoi step, da AppSphere.')
  if (r.azione === 'fallisci' && t.type === 'free_repeat') no('Un task a libera ripetizione non può fallire.')
  if (r.azione === 'salta' && !['recurring', 'simple_recurring', 'multiple'].includes(t.type))
    no(t.type === 'single' ? 'Un task singolo non ha una prossima volta: usa sposta, col nuovo giorno.' : 'Questo task non si può saltare.')
  if (r.azione === 'sposta') {
    if (t.type !== 'single') no('Si spostano solo i task singoli. Per gli altri c\'è salta, o la modifica da AppSphere.')
    const { giorno, ora } = nuovoMomento(r, t)
    if (giorno < oggi || ((r.nuovaOra || ora !== '00:00') && `${giorno} ${ora}` <= adesso)) no('Il nuovo momento è già passato.')
    if (giorno === giornoDi(t).giorno && ora === (giornoDi(t).ora || '00:00')) no('Il task è già in quel momento.')
  }
  if (r.azione === 'nascondi' && (t.type === 'free_repeat' || giornoDi(t).giorno >= oggi)) no('Si nascondono solo i task scaduti.')
  if (r.azione === 'mostra' && !t.nascosto_fino) no('Questo task non è nascosto.')
}

export function nuovoMomento(r: RichiestaAzione, t: Task) {
  return { giorno: r.nuovaData!, ora: r.nuovaOra ?? (giornoDi(t).ora || '00:00') }
}

// L'ultimo giorno nascosto, compreso: come nascondiTask() in tasks.html.
export function nascostoFino(oggi: string, giorni: number): string { return piuGiorni(oggi, giorni - 1) }

export function conScadenza(presets: unknown, scadenza: string) {
  return { ...(typeof presets === 'string' ? JSON.parse(presets) : presets as object), due_at: scadenza }
}
