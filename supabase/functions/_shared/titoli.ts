// ============================================================
// titoli.ts — i movimenti su titoli del conto UniCredit → operazioni e proventi di Finanza
//
// Funzioni pure, senza database: le usa sal-sync. Le causali che legge:
//   COMPERA TITOLI 906687 NOME REG.1449/26/ 26 DEP. 3045/ 400/ 0        → operazione
//   VENDITA TITOLI …  ·  OPERAZIONE IN TITOLI … REG.MACRO /24/ 183 DEP. → operazione
//   984291 NOME REG.… DEP. …  (senza il verbo)                          → operazione
//   RICAVO CEDOLE DEPOSITO TITOLI 3045/ 400/ 0 541528 NOME, 540211 ALTRO. → cedola
//   TITOLI - DIVIDENDI DEPOSITO TITOLI …  ·  DEPOSITO TITOLI …            → dividendo
// ⚠️ Acquisto o vendita lo dice il SEGNO dell'importo, non il verbo, che a volte manca.
// ⚠️ «CAPITAL GAIN» è una tassa: non è né l'una né l'altra cosa e si ignora.
// ⚠️ La causale NON porta il numero di quote: per questo le operazioni vanno confermate.
// ============================================================

export type Movimento = { id: string; date: string; amount: number; description: string };
export type Titolo = { codice: string; nome: string };
export type Letto =
  | { genere: 'operazione'; type: 'BUY' | 'SELL'; titolo: Titolo; ref: string }
  | { genere: 'provento'; tipo: 'cedola' | 'dividendo' | null; titoli: Titolo[] };

export function leggiCausale(m: Movimento): Letto | null {
  const s = (m.description || '').replace(/\s+/g, ' ').trim();
  if (!Number(m.amount) || /CAPITAL GAIN/i.test(s)) return null;
  const op = s.match(/(?:^|\s)(\d{6,7}) (.+?) REG\.\s*(.+?) DEP\./i);
  if (op) {
    return { genere: 'operazione', type: m.amount < 0 ? 'BUY' : 'SELL',
      titolo: { codice: op[1], nome: op[2].trim() }, ref: op[3].replace(/\s+/g, '') };
  }
  const pr = s.match(/DEPOSITO TITOLI \d+\/ ?\d+\/ ?\d+ (\d{6,7} .+)$/i);
  if (!pr || m.amount < 0) return null;
  const titoli = pr[1].replace(/ · .*$/, '').split(/, ?(?=\d{6,7} )/).map((t) => {
    const x = t.match(/^(\d{6,7}) (.+?)\.?$/)!;
    return { codice: x[1], nome: x[2].trim() };
  });
  const tipo = /CEDOL/i.test(s) ? 'cedola' : /DIVIDEND/i.test(s) ? 'dividendo' : null;
  return { genere: 'provento', tipo, titoli };
}

/** Divide un accredito cumulativo in proporzione ai pesi; se ne manca uno, in parti uguali.
 *  I centesimi che avanzano vanno all'ultimo, così la somma è l'accredito. */
export function dividi(importo: number, pesi: (number | null)[]): number[] {
  const p = pesi.every((x) => x != null && x > 0) ? pesi as number[] : pesi.map(() => 1);
  const tot = p.reduce((a, b) => a + b, 0);
  const out = p.map((x) => Math.round(importo * x / tot * 100) / 100);
  const resto = importo - out.reduce((a, b) => a + b, 0);
  out[out.length - 1] = Math.round((out[out.length - 1] + resto) * 100) / 100;
  return out;
}

const giorno = (d: string) => Math.round(Date.parse(String(d).slice(0, 10) + 'T00:00:00Z') / 86400000);
export const totale = (t: { quantity: number; price: number; commission?: number; type: string }) =>
  Number(t.quantity) * Number(t.price) + (t.type === 'BUY' ? 1 : -1) * Number(t.commission || 0);

/** L'operazione già in Finanza che corrisponde: stesso prodotto, verso e dossier, da 7 giorni prima
 *  a 2 dopo l'accredito (la banca contabilizza in ritardo). Fra più d'una, l'importo più vicino. */
export function giaRegistrata<T extends { id: string; product_id: string; dossier_id: string | null; type: string;
  date: string; quantity: number; price: number; commission?: number }>(
  txs: T[], usate: Set<string>, x: { product_id: string; dossier_id: string | null; type: string; date: string; total: number },
): { tx: T; uguale: boolean } | null {
  const g = giorno(x.date);
  const c = txs.filter((t) => !usate.has(t.id) && t.product_id === x.product_id && t.type === x.type &&
      (t.dossier_id || null) === (x.dossier_id || null) && giorno(t.date) >= g - 7 && giorno(t.date) <= g + 2)
    .map((tx) => ({ tx, d: Math.abs(totale(tx) - x.total) })).sort((a, b) => a.d - b.d)[0];
  return c ? { tx: c.tx, uguale: c.d <= 0.5 } : null;
}
