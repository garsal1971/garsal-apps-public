// ============================================================
// sal-sync v1.4.0 — sincronizzazione del Conto Personale (Spese Personali) e del conto di Ada
//
// ⚠️ Due conti, una regola sola: il corpo { conto: 'ada' } sceglie Spese Ada (tabelle ada_*,
// uso 'spese_ada', SOLO LE USCITE, e solo la carta salvata in cm_settings.ada_carta se c'è;
// nessun saldo). Senza 'conto' è il Conto Personale di sempre (CONTI.sal).
//
// Chi la chiama:
//   • il job pg_cron 'sal-sync', il 5 e il 28 di ogni mese (service role): tutti gli utenti che hanno
//     un conto spuntato 'spese_sal', e a lavoro finito una notifica su Telegram, telefono e
//     browser;
//   • il pulsante «🏦 Sincronizza dal conto» di spese-personali.html, col JWT dell'utente: il
//     suo solo conto, nessuna notifica (il riepilogo lo mostra la pagina).
//
// Cosa fa, per ogni conto: legge movimenti e saldo (_shared/eb-movimenti.ts), salva il saldo in
// cm_settings.sal_saldo, e importa in sal_transactions i movimenti che non ci sono già.
//
// ⚠️ I doppioni sono la stessa rete a tre maglie di indiceDoppioni() in spese-personali.html, e
// vanno cambiate insieme:
//   1. stesso external_id                        → certo, si salta;
//   2. stessa data + importo + descrizione       → certo, si salta;
//   3. stesso importo entro DUP_MARGINE giorni   → SOSPETTO: entra PROVVISORIO
//      (provvisorio = true, duplicato_di = il movimento che somiglia). Fuori dai totali finché
//      nella pagina non si dice «✓ Tieni» o «🗑 È un doppione».
// ⚠️ Le categorie si assegnano con le regole della fonte 'bank' di sal_merchant_map: stessa
// normalizzazione e stesso jolly «%» di normalizeMerchant / matcherRegola nella pagina.
// 🤝 Solo Conto Personale: dopo l'importazione i bonifici che sono una rata di un credito personale
// di Finanza si registrano in fnz_credit_payments (regola in _shared/crediti.ts). Si guarda tutto
// l'archivio, non i soli nuovi: un provvisorio tenuto dopo entra al giro seguente.
// 🔔 Se una rata è entrata si chiama prestiti-promemoria, che avvisa Rosa. { silenzioso: true }
// (solo service role) è lei che rilegge il conto prima di un avviso di ritardo: niente notifiche
// e niente richiamo.
// 📈 Solo Conto Personale: i movimenti su titoli (regole in _shared/titoli.ts, da TITOLI_DAL in poi)
// diventano cedole e dividendi in fnz_proventi, da soli, e acquisti e vendite in
// fnz_pending_transactions (source 'unicredit'), da confermare in Finanza: la causale non dice le
// quote. Una già registrata con lo stesso importo si aggancia in silenzio; con un importo diverso
// si propone di allinearla. { soloTitoli: true } rifà solo questo passo, senza leggere la banca:
// lo chiama Finanza dopo che si è abbinato un codice nuovo.
// ============================================================

import { createClient } from 'npm:@supabase/supabase-js@2';
import { createEnableBankingJWT, psuHeaders } from '../_shared/enable-banking.ts';
import { leggiMovimenti, type Saldo } from '../_shared/eb-movimenti.ts';
import { abbinaRate } from '../_shared/crediti.ts';
import { dividi, giaRegistrata, leggiCausale } from '../_shared/titoli.ts';

const VERSION = '1.4.0';
// Prima di questa data i movimenti su titoli sono stati registrati a mano: non si ripropongono.
const TITOLI_DAL = '2026-06-01';
const DUP_MARGINE = 3;          // giorni: lo stesso default della pagina
const SOVRAPPOSIZIONE = 7;      // si rilegge da 7 giorni prima dell'ultimo movimento in archivio
const PRIMA_VOLTA = 90;         // senza movimenti in archivio: gli ultimi 90 giorni
// entity_id è uuid: un id fisso per conto («la sincronizzazione di quel conto»).
type Conto = { uso: string; tx: string; mm: string; saldo: string | null; soloUscite: boolean;
  carta: string | null; entita: string; kind: string; nome: string; pagina: string; etichetta: string };
const CONTI: Record<string, Conto> = {
  sal: { uso: 'spese_sal', tx: 'sal_transactions', mm: 'sal_merchant_map', saldo: 'sal_saldo', soloUscite: false,
         carta: null, entita: '5a100000-0000-4000-8000-000000000001', kind: 'sal_sync',
         nome: 'Conto personale', pagina: 'Spese Personali', etichetta: 'Spese Personali' },
  ada: { uso: 'spese_ada', tx: 'ada_transactions', mm: 'ada_merchant_map', saldo: null, soloUscite: true,
         carta: 'ada_carta', entita: '5a100000-0000-4000-8000-000000000004', kind: 'ada_sync',
         nome: 'Spese Ada', pagina: 'Spese Ada', etichetta: 'Spese Ada' },
};

const cors = {
  'Access-Control-Allow-Origin': '*',
  'Access-Control-Allow-Headers': 'authorization, x-client-info, apikey, content-type',
  'Access-Control-Allow-Methods': 'POST, OPTIONS',
};

/** role e sub del JWT: la firma l'ha già verificata la piattaforma (verify_jwt). */
function chiChiama(req: Request): { role: string | null; sub: string | null } {
  const t = (req.headers.get('Authorization') || '').replace(/^Bearer\s+/i, '');
  try {
    const p = JSON.parse(atob(t.split('.')[1].replace(/-/g, '+').replace(/_/g, '/')));
    return { role: p.role ?? null, sub: p.sub ?? null };
  } catch { return { role: null, sub: null }; }
}

// ── Le regole dei negozi: gemelle di spese-personali.html ──────────────────────
const POS_MERCHANT_RE = /\bDI\s+[A-Z]{3}\s+[\d.,]+\s+(.+)$/i;
const merchantText = (desc: string) => {
  const s = (desc || '').replace(/\s+/g, ' ').trim();
  const m = s.match(POS_MERCHANT_RE);
  return (m && m[1].trim()) || s;
};
const normalizeMerchant = (desc: string) => merchantText(desc).toUpperCase().replace(/[*#]?\s*\d{3,}$/, '').trim();
const RE_SPECIALI = /[.*+?^${}()|[\]\\]/g;
function aggancia(key: string, hay: string): boolean {
  const k = (key || '').trim().toUpperCase();
  if (!k) return false;
  if (!k.includes('%')) return hay.includes(k);
  return new RegExp(k.split('%').map((p) => p.replace(RE_SPECIALI, '\\$&')).join('.*')).test(hay);
}
const peso = (key: string) => (key || '').replace(/%/g, '').length;
const CARD_IN_DESC_RE = /\bCARTA\s+(\d{4,})\b/i;
const cardFromDescription = (desc: string) => ((desc || '').match(CARD_IN_DESC_RE) || [])[1] || null;

// ── I doppioni: gemelli di indiceDoppioni() ─────────────────────────────────────
const chiaveEsatta = (data: string, importo: number, desc: string) =>
  `${data}|${(+importo).toFixed(2)}|${(desc || '').replace(/\s+/g, ' ').trim().toLowerCase()}`;
const numeroGiorno = (d: string) => Math.round(new Date(`${(d || '').slice(0, 10)}T00:00:00Z`).getTime() / 86400000);

// Fra i saldi si preferisce il contabile: gemello di sceltaSaldo() nella pagina.
const TIPI_SALDO = ['CLBD', 'ITBD', 'closingBooked', 'interimBooked', 'CLAV', 'ITAV', 'interimAvailable', 'closingAvailable', 'XPCD', 'expected'];
function sceltaSaldo(balances: Saldo[]): Saldo | null {
  const lista = (balances || []).filter((b) => Number.isFinite(Number(b.amount)));
  if (!lista.length) return null;
  const rango = (b: Saldo) => { const i = TIPI_SALDO.findIndex((t) => (b.name || '').toLowerCase().includes(t.toLowerCase())); return i < 0 ? 99 : i; };
  return lista.slice().sort((a, b) => rango(a) - rango(b))[0];
}

Deno.serve(async (req) => {
  if (req.method === 'OPTIONS') return new Response(null, { status: 204, headers: cors });
  const json = (p: unknown, status = 200) =>
    new Response(JSON.stringify(p), { status, headers: { ...cors, 'Content-Type': 'application/json' } });

  const appId = Deno.env.get('ENABLE_BANKING_APP_ID');
  const pem = Deno.env.get('ENABLE_BANKING_PRIVATE_KEY');
  const url = Deno.env.get('SUPABASE_URL')!;
  const service = Deno.env.get('SUPABASE_SERVICE_ROLE_KEY')!;
  if (!appId || !pem) return json({ error: { message: 'Secrets di Enable Banking mancanti.' } }, 500);

  const { role, sub } = chiChiama(req);
  const daJob = role === 'service_role';
  if (!daJob && !(role === 'authenticated' && sub)) return json({ error: { message: 'Non autorizzato.' } }, 401);

  let body: { dateFrom?: string; conto?: string; silenzioso?: boolean; soloTitoli?: boolean } = {};
  try { body = await req.json(); } catch { /* corpo vuoto: va bene */ }
  const C = CONTI[body.conto || 'sal'];
  if (!C) return json({ error: { message: `Conto sconosciuto: ${body.conto}` } }, 400);
  const dateFromChiesta = /^\d{4}-\d{2}-\d{2}$/.test(body.dateFrom || '') ? body.dateFrom! : null;

  const silenzioso = daJob && body.silenzioso === true;
  const sb = createClient(url, service);
  const leggiTutto = async (q: () => any) => {
    const out: any[] = [];
    for (let da = 0; ; da += 1000) {
      const { data, error } = await q().range(da, da + 999);
      if (error) throw error;
      out.push(...(data || []));
      if (!data || data.length < 1000) break;
    }
    return out;
  };

  if (body.soloTitoli) {
    if (daJob || !sub) return json({ error: { message: 'soloTitoli vuole un utente.' } }, 400);
    try { return json({ ok: true, version: VERSION, titoli: await registraTitoli(sb, sub, leggiTutto) }); }
    catch (e) { return json({ ok: false, error: { message: (e as Error).message || String(e) } }, 500); }
  }

  try {
    // I conti da sincronizzare: per un utente il suo più recente, per il job uno per utente.
    let qc = sb.from('cm_bank_connections').select('*').contains('uses', [C.uso]).not('account_id', 'is', null)
      .order('created_at', { ascending: false });
    if (!daJob) qc = qc.eq('user_id', sub);
    const { data: conns, error: ec } = await qc;
    if (ec) throw ec;
    const perUtente = new Map<string, any>();
    for (const c of conns || []) if (!perUtente.has(c.user_id)) perUtente.set(c.user_id, c);
    if (!perUtente.size) {
      return json({ ok: false, error: { message: `Nessun conto spuntato «${C.etichetta}» in Finanza → Banche e Conti.` } }, daJob ? 200 : 404);
    }

    const jwt = await createEnableBankingJWT(appId, pem);
    const psu = daJob ? {} : psuHeaders(req);
    const esiti: any[] = [];

    // La carta (solo Spese Ada): quella scelta nella pagina, salvata in cm_settings. Vuota = tutte.
    let carta = '';
    if (C.carta) {
      const { data: rc } = await sb.from('cm_settings').select('value').eq('key', C.carta).maybeSingle();
      try { carta = String(JSON.parse(rc?.value || '{}').carta || '').trim(); } catch { carta = ''; }
    }

    for (const [userId, conn] of perUtente) {
      const esito: any = { user_id: userId, conto: conn.id };
      try {
        const archivio = await leggiTutto(() => sb.from(C.tx)
          .select('id,date,amount,description,external_id').eq('user_id', userId).order('date', { ascending: true }));
        const regole = await leggiTutto(() => sb.from(C.mm)
          .select('merchant_key,category_id,source').eq('user_id', userId));
        const regoleBank = regole.filter((r) => (r.source || 'bank') === 'bank' && r.merchant_key);

        // Da quando leggere: l'ultimo movimento meno qualche giorno (la banca contabilizza in
        // ritardo), oppure la data chiesta dalla pagina. I doppioni li toglie l'indice.
        const ultima = archivio.length ? archivio[archivio.length - 1].date : null;
        const dateFrom = dateFromChiesta || (ultima
          ? new Date(new Date(ultima + 'T00:00:00Z').getTime() - SOVRAPPOSIZIONE * 86400000).toISOString().slice(0, 10)
          : new Date(Date.now() - PRIMA_VOLTA * 86400000).toISOString().slice(0, 10));

        const letti = await leggiMovimenti(conn.account_id, jwt, psu, dateFrom);

        // Il saldo vero del conto, come salvaSaldo() della pagina (stessa forma del JSON).
        const b = C.saldo ? sceltaSaldo(letti.balances) : null;
        if (b && C.saldo) {
          const v = { importo: Number(b.amount), valuta: b.currency || 'EUR', data: b.date || null,
                      tipo: b.name || null, conto: conn.id, letto_il: new Date().toISOString() };
          const { error: es } = await sb.from('cm_settings').upsert({ key: C.saldo, value: JSON.stringify(v) }, { onConflict: 'key' });
          if (es) console.warn('[sal-sync] saldo non salvato', es.message);
          esito.saldo = v.importo;
        }

        // L'indice dei doppioni sull'archivio (provvisori compresi).
        const perExternal = new Set(archivio.filter((t) => t.external_id).map((t) => t.external_id));
        const esatti = new Set(archivio.map((t) => chiaveEsatta(String(t.date).slice(0, 10), t.amount, t.description)));
        const perImporto = new Map<string, any[]>();
        for (const t of archivio) {
          const k = (+t.amount).toFixed(2);
          if (!perImporto.has(k)) perImporto.set(k, []);
          perImporto.get(k)!.push(t);
        }

        const righe: any[] = [];
        let saltati = 0;
        let fuoriCarta = 0;
        for (const t of letti.transactions) {
          const data = (t.bookingDate || t.valueDate || '').slice(0, 10);
          if (!t.amount || !data) continue;
          if (C.soloUscite && t.amount > 0) continue;
          const cartaTx = t.card?.identification || cardFromDescription(t.description) || null;
          // Come il filtro per carta di spese-ada.html: con una carta scelta, i movimenti senza carta restano fuori.
          if (carta && cartaTx !== carta) { fuoriCarta++; continue; }
          // La descrizione come la compone la pagina: causale + controparte, senza ripetizioni.
          const descrizione = [t.description, t.counterpartyName].map((s) => (s || '').trim()).filter(Boolean)
            .filter((p, i, arr) => !arr.slice(0, i).some((q) => q.toLowerCase().includes(p.toLowerCase())))
            .join(' · ') || t.bankTransactionCode || 'Movimento';
          if ((t.externalId && perExternal.has(t.externalId)) || esatti.has(chiaveEsatta(data, t.amount, descrizione))) {
            saltati++; continue;
          }
          const g = numeroGiorno(data);
          const simile = (perImporto.get((+t.amount).toFixed(2)) || [])
            .map((x) => ({ x, scarto: Math.abs(numeroGiorno(x.date) - g) }))
            .filter((y) => y.scarto <= DUP_MARGINE)
            .sort((a, b2) => a.scarto - b2.scarto)[0]?.x || null;
          const hay = normalizeMerchant(descrizione);
          const regola = hay ? regoleBank.filter((r) => aggancia(r.merchant_key, hay))
            .sort((a, b2) => peso(b2.merchant_key) - peso(a.merchant_key) || b2.merchant_key.length - a.merchant_key.length)[0] : null;
          righe.push({
            user_id: userId, bank_connection_id: conn.id, external_id: t.externalId,
            date: data, amount: t.amount, currency: t.currency, description: descrizione,
            category_id: regola?.category_id || null,
            card_identification: cartaTx,
            type: t.bankTransactionCode || null, import_source: 'bank', raw: t,
            provvisorio: !!simile, duplicato_di: simile?.id || null,
          });
          if (t.externalId) perExternal.add(t.externalId);
        }

        let inseriti: any[] = [];
        if (righe.length) {
          const { data: ins, error: ei } = await sb.from(C.tx)
            .upsert(righe, { onConflict: 'bank_connection_id,external_id', ignoreDuplicates: true })
            .select('id,category_id,provvisorio');
          if (ei) throw ei;
          inseriti = ins || [];
        }
        esito.importati = inseriti.length;
        esito.provvisori = inseriti.filter((r) => r.provvisorio).length;
        esito.senza_categoria = inseriti.filter((r) => !r.category_id).length;
        esito.saltati = saltati + (righe.length - inseriti.length);
        esito.dal = dateFrom;
        if (carta) { esito.carta = carta; esito.fuori_carta = fuoriCarta; }
        esito.troncato = letti.truncated;
        if (C.uso === 'spese_sal') {
          // Un guasto qui non deve far risultare fallita un'importazione riuscita.
          try { esito.rate = await registraRate(sb, userId, leggiTutto); }
          catch (e) { esito.rate_errore = (e as Error).message || String(e); console.warn('[sal-sync] rate dei crediti', esito.rate_errore); }
          try { esito.titoli = await registraTitoli(sb, userId, leggiTutto); }
          catch (e) { esito.titoli_errore = (e as Error).message || String(e); console.warn('[sal-sync] titoli', esito.titoli_errore); }
        }

        await sb.from('cm_sync_log').insert({
          user_id: userId, bank_connection_id: conn.id, finished_at: new Date().toISOString(),
          status: 'success', imported_count: esito.importati,
          error_message: `sal-sync ${VERSION} ${C.kind}${daJob ? ' (job)' : ''} · dal ${dateFrom} · ${letti.transactions.length} letti, ` +
            `${esito.importati} importati (${esito.provvisori} provvisori, ${esito.senza_categoria} senza categoria), ${esito.saltati} già presenti`,
        });
      } catch (e) {
        esito.errore = (e as Error).message || String(e);
        await sb.from('cm_sync_log').insert({
          user_id: userId, bank_connection_id: conn.id, finished_at: new Date().toISOString(),
          status: 'error', imported_count: 0, error_message: `sal-sync ${VERSION} ${C.kind}: ${esito.errore}`,
        });
      }

      // La notifica: solo dal job — dal pulsante il riepilogo lo mostra la pagina.
      if (daJob && !silenzioso) {
        try { await notifica(sb, userId, esito, C); } catch (e) { console.warn('[sal-sync] notifica non accodata', (e as Error).message); }
      }
      esiti.push(esito);
    }

    if (!silenzioso && esiti.some((e) => e.rate?.length)) {
      await fetch(`${url}/functions/v1/prestiti-promemoria`, {
        method: 'POST', headers: { Authorization: `Bearer ${service}`, 'Content-Type': 'application/json' }, body: '{}',
      }).catch((e) => console.warn('[sal-sync] avviso a Rosa', (e as Error).message));
    }
    if (daJob && !silenzioso) {
      await fetch(`${url}/functions/v1/send-notifications`, {
        method: 'POST', headers: { Authorization: `Bearer ${service}`, 'Content-Type': 'application/json' }, body: '{}',
      }).catch(() => {});
    }
    console.log('[sal-sync]', JSON.stringify(esiti));
    const unico = !daJob ? esiti[0] : null;
    if (unico?.errore) return json({ ok: false, error: { message: unico.errore } }, 502);
    return json({ ok: true, version: VERSION, esiti });
  } catch (e) {
    console.error('[sal-sync] errore', e);
    return json({ ok: false, error: { message: (e as Error).message || String(e) } }, 500);
  }
});

/** Le rate dei crediti personali arrivate sul conto: torna quelle registrate in questo giro. */
async function registraRate(sb: any, userId: string, leggiTutto: (q: () => any) => Promise<any[]>) {
  const { data: crediti, error } = await sb.from('fnz_credits').select('*').eq('user_id', userId);
  if (error) throw error;
  if (!crediti?.length) return [];
  const incassi = await leggiTutto(() => sb.from('fnz_credit_payments').select('*').eq('user_id', userId).order('id'));
  const prima = crediti.map((c: any) => String(c.giorno_prima_rata)).sort()[0];
  const da = new Date(Date.parse(prima + 'T00:00:00Z') - 40 * 86400000).toISOString().slice(0, 10);
  const movimenti = await leggiTutto(() => sb.from('sal_transactions').select('id,date,amount,description,provvisorio')
    .eq('user_id', userId).eq('provvisorio', false).gt('amount', 0).gte('date', da).order('id'));
  const { nuovi, aggancia } = abbinaRate(crediti, incassi, movimenti);
  for (const a of aggancia) {
    const { error: ea } = await sb.from('fnz_credit_payments').update({ sal_transaction_id: a.sal_transaction_id }).eq('id', a.id);
    if (ea) throw ea;
  }
  if (!nuovi.length) return [];
  const { data: ins, error: ei } = await sb.from('fnz_credit_payments')
    .upsert(nuovi, { onConflict: 'sal_transaction_id', ignoreDuplicates: true }).select('credit_id,data,importo');
  if (ei) throw ei;
  return (ins || []).map((p: any) => ({ credito: crediti.find((c: any) => c.id === p.credit_id)?.name, data: p.data, importo: Number(p.importo) }));
}

/** Cedole, dividendi, acquisti e vendite dal conto a Finanza. Torna cosa è entrato e cosa aspetta. */
async function registraTitoli(sb: any, userId: string, leggiTutto: (q: () => any) => Promise<any[]>) {
  const ok = ({ data, error }: any) => { if (error) throw error; return data; };
  const movimenti = await leggiTutto(() => sb.from('sal_transactions').select('id,date,amount,description')
    .eq('user_id', userId).eq('provvisorio', false).gte('date', TITOLI_DAL).order('date').order('id'));
  const abbinati = new Map<string, any>((await leggiTutto(() => sb.from('fnz_titoli_banca').select('*')
    .eq('user_id', userId).order('codice'))).map((t: any) => [t.codice, t]));
  const proventi = await leggiTutto(() => sb.from('fnz_proventi').select('product_id,sal_transaction_id,importo,stimato,data')
    .eq('user_id', userId).order('data').order('id'));
  const attese = await leggiTutto(() => sb.from('fnz_pending_transactions').select('*').eq('user_id', userId).order('id'));
  const txs = await leggiTutto(() => sb.from('fnz_transactions')
    .select('id,product_id,dossier_id,type,date,quantity,price,commission').eq('user_id', userId).order('id'));
  const prodotti = new Map<string, any>((await leggiTutto(() => sb.from('fnz_products').select('id,name,asset_type')
    .eq('user_id', userId).order('id'))).map((p: any) => [p.id, p]));

  const nuoviCodici = new Map<string, string>();
  const abbinato = (codice: string) => { const t = abbinati.get(codice); return t?.product_id && t?.portfolio_id ? t : null; };
  const incassato = new Set(proventi.map((p: any) => p.sal_transaction_id).filter(Boolean));
  const righeProventi: any[] = [];
  const entrati: { nome: string; importo: number }[] = [];
  const gruppi = new Map<string, any>();

  for (const m of movimenti) {
    const l = leggiCausale({ ...m, amount: Number(m.amount) });
    if (!l) continue;
    const titoli = l.genere === 'operazione' ? [l.titolo] : l.titoli;
    for (const t of titoli) if (!abbinati.has(t.codice)) nuoviCodici.set(t.codice, t.nome);
    if (l.genere === 'provento') {
      // Finché un titolo dell'accredito non è abbinato non si registra niente: a metà non tornerebbe.
      if (incassato.has(m.id) || !titoli.every((t) => abbinato(t.codice))) continue;
      const legati = titoli.map((t) => abbinato(t.codice));
      // Il peso di ciascuno è il suo ultimo accredito certo.
      const pesi = legati.map((t) => {
        const ult = proventi.filter((p: any) => p.product_id === t.product_id && !p.stimato).pop();
        return ult ? Number(ult.importo) : null;
      });
      const quote = titoli.length > 1 ? dividi(Number(m.amount), pesi) : [Number(m.amount)];
      legati.forEach((t, i) => {
        const p = prodotti.get(t.product_id);
        if (quote[i] <= 0) return;
        righeProventi.push({
          user_id: userId, portfolio_id: t.portfolio_id, product_id: t.product_id,
          tipo: l.tipo || (p?.asset_type === 'bond' ? 'cedola' : 'dividendo'), data: m.date, importo: quote[i],
          stimato: titoli.length > 1, sal_transaction_id: m.id,
          note: titoli.length > 1 ? 'Accredito cumulativo, quota stimata' : null,
        });
        entrati.push({ nome: p?.name || titoli[i].nome, importo: quote[i] });
      });
      continue;
    }
    // Un ordine può avere più eseguiti con lo stesso numero di registrazione: sono una riga sola.
    const k = `${l.titolo.codice}|${l.type}|${l.ref}`;
    const g = gruppi.get(k) || { ...l, movimenti: [], date: m.date };
    g.movimenti.push(m); gruppi.set(k, g);
  }

  if (nuoviCodici.size) {
    ok(await sb.from('fnz_titoli_banca').upsert([...nuoviCodici].map(([codice, nome]) => ({ user_id: userId, codice, nome })),
      { onConflict: 'user_id,codice', ignoreDuplicates: true }));
  }
  if (righeProventi.length) {
    ok(await sb.from('fnz_proventi').upsert(righeProventi, { onConflict: 'sal_transaction_id,product_id', ignoreDuplicates: true }));
  }

  const visti = new Set(attese.flatMap((a: any) => a.sal_transaction_ids || []));
  const refUsati = new Set(attese.filter((a: any) => a.source === 'unicredit').map((a: any) => a.source_ref));
  const usate = new Set<string>(attese.map((a: any) => a.transaction_id).filter(Boolean));
  let daConfermare = 0;
  for (const g of gruppi.values()) {
    const t = abbinato(g.titolo.codice);
    const aperta = attese.find((a: any) => a.source === 'unicredit' && a.status === 'pending' &&
      a.codice_banca === g.titolo.codice && a.type === g.type && (a.sal_transaction_ids || []).some((id: string) => g.movimenti.some((m: any) => m.id === id)));
    const nuovi = g.movimenti.filter((m: any) => !visti.has(m.id));
    if (!nuovi.length && !(aperta && t && !aperta.product_id)) continue;
    // Eseguiti arrivati dopo: si sommano alla riga ancora aperta, o ne fanno una nuova.
    const miei = aperta ? g.movimenti.filter((m: any) => !visti.has(m.id) || aperta.sal_transaction_ids.includes(m.id)) : nuovi;
    const total = Math.round(Math.abs(miei.reduce((s: number, m: any) => s + Number(m.amount), 0)) * 100) / 100;
    const simile = t ? giaRegistrata(txs, usate, { product_id: t.product_id, dossier_id: t.dossier_id, type: g.type, date: g.date, total }) : null;
    if (simile) usate.add(simile.tx.id);
    const riga: any = {
      codice_banca: g.titolo.codice, product_name: g.titolo.nome, product_id: t?.product_id || null,
      portfolio_id: t?.portfolio_id || null, dossier_id: t?.dossier_id || null,
      type: g.type, total, date: g.date, sal_transaction_ids: miei.map((m: any) => m.id),
      allinea_transaction_id: simile && !simile.uguale ? simile.tx.id : null,
      quantity: simile ? Number(simile.tx.quantity) : null,
      price: simile ? total / Number(simile.tx.quantity) : null,
      ...(simile?.uguale ? { status: 'confirmed', transaction_id: simile.tx.id, decided_at: new Date().toISOString(), notes: 'Già in Finanza con lo stesso importo' } : {}),
    };
    if (aperta) ok(await sb.from('fnz_pending_transactions').update(riga).eq('id', aperta.id));
    else {
      let ref = g.ref;
      for (let n = 2; refUsati.has(ref); n++) ref = `${g.ref}#${n}`;
      refUsati.add(ref);
      ok(await sb.from('fnz_pending_transactions').insert({ user_id: userId, source: 'unicredit', source_ref: ref, ...riga }));
      if (!simile?.uguale) daConfermare++;
    }
  }
  const daAbbinare = [...nuoviCodici].map(([, nome]) => nome);
  return { proventi: entrati, da_confermare: daConfermare, da_abbinare: daAbbinare };
}

/** Una riga di coda per canale (Telegram, telefono, browser), come sc-promemoria: la regola
 *  'spese' nasce SPENTA e serve solo come rule_id. */
async function notifica(sb: any, userId: string, e: any, C: Conto) {
  const titolo = e.errore ? `⚠️ ${C.nome}: sincronizzazione fallita` : `🏦 ${C.nome} sincronizzato`;
  const corpo = e.errore
    ? `${e.errore}\nRiprova da ${C.pagina} → Movimenti.`
    : [
        `${e.importati} movimenti importati`,
        e.senza_categoria ? `${e.senza_categoria} senza categoria` : null,
        e.provvisori ? `⚠️ ${e.provvisori} provvisori da verificare (possibili doppioni)` : null,
        ...(e.rate || []).map((r: any) => `🤝 Rata incassata: ${r.credito}, ${r.importo.toLocaleString('it-IT', { style: 'currency', currency: 'EUR' })}`),
        e.titoli?.proventi?.length ? `💶 Cedole e dividendi: ${e.titoli.proventi.map((p: any) => `${p.nome} ${p.importo.toLocaleString('it-IT', { style: 'currency', currency: 'EUR' })}`).join(', ')}` : null,
        e.titoli?.da_confermare ? `📥 ${e.titoli.da_confermare} operazioni su titoli da confermare in Finanza` : null,
        e.titoli?.da_abbinare?.length ? `❓ Titoli da abbinare in Finanza: ${e.titoli.da_abbinare.join(', ')}` : null,
        e.titoli_errore ? `⚠️ Movimenti su titoli non registrati: ${e.titoli_errore}` : null,
        e.rate_errore ? `⚠️ Rate dei crediti non registrate: ${e.rate_errore}` : null,
        e.saldo != null ? `Saldo: ${Number(e.saldo).toLocaleString('it-IT', { style: 'currency', currency: 'EUR' })}` : null,
      ].filter(Boolean).join('\n');

  const canali: string[] = [];
  const { data: imp } = await sb.from('cm_user_notification_settings').select('telegram_enabled,telegram_chat_id').eq('user_id', userId).maybeSingle();
  if (imp?.telegram_enabled && imp?.telegram_chat_id) canali.push('telegram');
  const { data: disp } = await sb.from('cm_push_devices').select('platform').eq('user_id', userId).eq('enabled', true);
  if ((disp || []).some((d: any) => d.platform !== 'web')) canali.push('android');
  if ((disp || []).some((d: any) => d.platform === 'web')) canali.push('browser');

  const oggi = new Date().toISOString().slice(0, 10);
  const ora = new Date().toISOString().slice(11, 16);
  const righe = [];
  for (const channel of canali) {
    const { data: regola, error: er } = await sb.from('cm_notification_rules').upsert({
      user_id: userId, app: 'spese', entity_id: C.entita, entity_type: 'task', channel,
      entity_title: C.nome, enabled: false, reminder_presets: { kind: C.kind }, notification_spec: {},
    }, { onConflict: 'user_id,app,entity_id,channel' }).select('id').single();
    if (er) throw er;
    righe.push({
      rule_id: regola.id, user_id: userId, app: 'spese', entity_id: C.entita,
      title: titolo, body: corpo, channel, fire_at: new Date().toISOString(), status: 'pending',
      occurrence_id: `${regola.id}:${oggi}:${ora}`, metadata: { telegram_cancel_button: false },
    });
  }
  if (righe.length) {
    const { error } = await sb.from('cm_notification_queue').insert(righe);
    if (error) throw error;
  }
}
