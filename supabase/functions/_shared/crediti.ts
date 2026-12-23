// Crediti personali (fnz_credits): piano, residuo sugli incassi veri, e quali bonifici del Conto
// Personale sono una rata. Funzioni pure, usate da save-snapshot, sal-sync
// e prestiti-promemoria (gli avvisi a Rosa).
// ⚠️ pianoCredito e residuoCredito sono gemelle di pianoCredito / computeCreditValue in
// finanza.html: cambiarle insieme.
type Row = Record<string, any>;
const cent = (x: number) => Math.round(x * 100) / 100;

export function pianoCredito(c: Row) {
  const n = parseInt(String(c.totale_rate), 10), i = (Number(c.interesse) || 0) / 100 / 12;
  let residuo = Number(c.capitale);
  const rata = cent(i > 0 ? residuo * i / (1 - Math.pow(1 + i, -n)) : residuo / n);
  const [y, m, d] = String(c.giorno_prima_rata).split("-").map(Number);
  const righe: { n: number; data: string; rata: number; interessi: number; capitale: number; residuo: number }[] = [];
  for (let k = 0; k < n; k++) {
    const ultimo = new Date(Date.UTC(y, m + k, 0)).getUTCDate();
    const data = new Date(Date.UTC(y, m - 1 + k, Math.min(d, ultimo))).toISOString().slice(0, 10);
    const interessi = cent(residuo * i);
    const capitale = k === n - 1 ? residuo : Math.min(residuo, cent(rata - interessi));
    residuo = cent(residuo - capitale);
    righe.push({ n: k + 1, data, rata: cent(capitale + interessi), interessi, capitale, residuo });
  }
  return { rata, righe };
}

/** Gli incassi coprono le rate in ordine; su una rata coperta a metà, prima gli interessi. */
export function residuoCredito(c: Row, incassi: Row[], oggi: string) {
  const { rata, righe } = pianoCredito(c);
  let resta = cent(incassi
    .filter((p) => p.credit_id === c.id && !p.escluso && String(p.data) <= oggi)
    .reduce((s, p) => s + Number(p.importo), 0));
  let residuo = Number(c.capitale), pagate = 0;
  for (const r of righe) {
    if (resta >= r.rata) { resta = cent(resta - r.rata); residuo = r.residuo; pagate++; continue; }
    residuo = cent(residuo - Math.max(0, cent(resta - r.interessi)));
    break;
  }
  return { residuo, pagate, rata, prossima: righe[pagate] ?? null };
}

/** Le parole del nome del credito che il testo del bonifico deve contenere (almeno una). */
export const paroleCredito = (nome: string): string[] =>
  (String(nome || "").toLowerCase().match(/\p{L}{3,}/gu) || []);

const giorno = (d: string) => Date.parse(`${String(d).slice(0, 10)}T00:00:00Z`) / 86400000;
const ANTICIPO = 31;   // giorni prima della prima rata da cui un bonifico può essere una rata
const VICINO = 5;      // giorni entro cui un incasso senza movimento è lo stesso bonifico

/**
 * I movimenti del conto che sono una rata e non sono ancora registrati: importo ESATTO della rata
 * (o della prossima, perché l'ultima chiude i centesimi) e una parola del nome nel testo.
 * `nuovi` si inseriscono; `aggancia` sono incassi già scritti (a mano, o rimasti senza movimento)
 * a cui dare il movimento, invece di contare due volte lo stesso bonifico.
 */
export function abbinaRate(crediti: Row[], incassi: Row[], movimenti: Row[]) {
  const tutti = incassi.map((p) => ({ ...p }));
  const visti = new Set(tutti.map((p: Row) => p.sal_transaction_id).filter(Boolean));
  const nuovi: Row[] = [], aggancia: { id: string; sal_transaction_id: string }[] = [];
  for (const t of movimenti.slice().sort((a, b) => String(a.date).localeCompare(String(b.date)))) {
    if (t.provvisorio || !(Number(t.amount) > 0) || visti.has(t.id)) continue;
    const data = String(t.date).slice(0, 10), importo = cent(Number(t.amount));
    const testo = new Set(String(t.description || "").toLowerCase().match(/\p{L}+/gu) || []);
    const candidati = crediti
      .filter((c) => giorno(data) >= giorno(c.giorno_prima_rata) - ANTICIPO && paroleCredito(c.name).some((p) => testo.has(p)))
      .map((c) => ({ c, st: residuoCredito(c, tutti, "9999-12-31") }))
      .filter(({ st }) => st.prossima && (importo === st.rata || importo === st.prossima.rata))
      .sort((a, b) => a.st.pagate - b.st.pagate);
    const orfano = tutti
      .filter((p: Row) => !p.sal_transaction_id && cent(Number(p.importo)) === importo && Math.abs(giorno(p.data) - giorno(data)) <= VICINO
        && crediti.some((c) => c.id === p.credit_id && paroleCredito(c.name).some((w) => testo.has(w))))
      .sort((a: Row, b: Row) => Math.abs(giorno(a.data) - giorno(data)) - Math.abs(giorno(b.data) - giorno(data)))[0];
    if (orfano) {
      orfano.sal_transaction_id = t.id;
      aggancia.push({ id: orfano.id, sal_transaction_id: t.id });
    } else if (candidati.length) {
      const c = candidati[0].c;
      const p = { user_id: c.user_id, credit_id: c.id, data, importo, sal_transaction_id: t.id };
      tutti.push({ ...p, escluso: false });
      nuovi.push(p);
    }
  }
  return { nuovi, aggancia };
}

export type Avviso = { credit_id: string; name: string; rata: number; tipo: "scadenza" | "pagamento" | "ritardo"; data: string; importo: number; residuo: number };
const PREAVVISO = 3;    // giorni prima della scadenza
const TOLLERANZA = 7;   // giorni dopo la scadenza: lo stesso limite di «in ritardo» nelle pagine
const RECENTE = 7;      // un incasso registrato da più giorni non si annuncia più

/**
 * Gli avvisi da mandare oggi e non ancora mandati.
 *  - scadenza: rata non pagata che scade da oggi a 3 giorni (chi ha saltato il giorno giusto recupera);
 *  - ritardo: rata non pagata scaduta da più di 7 giorni;
 *  - pagamento: rata coperta grazie a un incasso registrato negli ultimi 7 giorni.
 */
export function avvisiCrediti(crediti: Row[], incassi: Row[], mandati: Row[], oggi: string): Avviso[] {
  const gia = new Set(mandati.map((a) => `${a.credit_id}|${a.rata}|${a.tipo}`));
  const out: Avviso[] = [];
  for (const c of crediti) {
    const st = residuoCredito(c, incassi, oggi);
    const vecchi = incassi.filter((p) => giorno(oggi) - giorno(p.created_at) > RECENTE);
    const prima = residuoCredito(c, vecchi, oggi).pagate;
    for (const r of pianoCredito(c).righe) {
      const manca = giorno(r.data) - giorno(oggi);
      const tipo = r.n <= st.pagate ? (r.n > prima ? "pagamento" : null)
        : manca >= 0 && manca <= PREAVVISO ? "scadenza"
        : -manca > TOLLERANZA ? "ritardo" : null;
      if (tipo && !gia.has(`${c.id}|${r.n}|${tipo}`)) {
        out.push({ credit_id: c.id, name: c.name, rata: r.n, tipo, data: r.data, importo: r.rata, residuo: st.residuo });
      }
    }
  }
  return out;
}
