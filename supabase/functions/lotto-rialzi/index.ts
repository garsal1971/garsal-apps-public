// ============================================================
// lotto-rialzi v1.2.0 — avviso quando un titolo del «lotto da vendere» sale
//
// Chi la chiama: il solo job pg_cron 'lotto-rialzi' (service role), ogni 30 minuti nei giorni
// feriali. Qualunque altro chiamante riceve 401.
//
// Cosa fa:
//   1. legge cm_settings.lotto_rialzi = {"tickers": ["…"], "soglia": 2, "passo": 0.5} — ⚠️ la lista dei titoli
//      sta nel database e NON qui: la repo è pubblica;
//   2. per ogni titolo legge da Yahoo (chart API) prezzo attuale e chiusura del giorno prima;
//   3. ⚠️ lavora solo a mercato aperto: lo dice Yahoo (currentTradingPeriod.regular), quindi
//      ora legale e festività USA si gestiscono da sé, senza un calendario scritto qui;
//   4. un titolo a +soglia% o più sulla chiusura di ieri si segnala la prima volta, e di nuovo
//      ogni volta che sale di altri `passo` punti (di partenza 0,5) sull'ULTIMO avviso:
//      +2,0 → +2,5 → +3,0. Gli ultimi avvisi stanno in cm_settings.lotto_rialzi_stato =
//      {"giorno": "AAAA-MM-GG", "avvisati": {"TICKER": pct}} (giorno di New York);
//   5. la notifica va su Telegram e sul telefono come righe di cm_notification_queue (app
//      'spese', regola SPENTA che serve solo come rule_id, come sal-sync), poi send-notifications;
//   6. (v1.2.0) UNA notifica per titolo: un nuovo avviso dello stesso titolo cancella i precedenti
//      — su Telegram cancellando il messaggio (telegram_message_id), sul telefono mandando gli id
//      delle vecchie righe android in metadata.sostituisce, che l'APK nativa (≥ 1.0.182) chiude;
//   7. (v1.2.0) un titolo che non sta più in nessun dossier (fnz_posizioni) non si segnala: le
//      vendite vanno registrate in Finanza, o il titolo continua a essere seguito.
// ============================================================

import { createClient } from 'npm:@supabase/supabase-js@2';

const VERSION = '1.2.0';
const ENTITA = '5a100000-0000-4000-8000-000000000010';   // «gli avvisi del lotto da vendere»
const SOGLIA_DEFAULT = 2;
const PASSO_DEFAULT = 0.5;   // punti % in più sull'ultimo avviso per avvisare di nuovo

const json = (b: unknown, s = 200) => new Response(JSON.stringify(b), { status: s, headers: { 'Content-Type': 'application/json' } });

function ruolo(req: Request): string | null {
  const t = (req.headers.get('Authorization') || '').replace(/^Bearer\s+/i, '');
  try { return JSON.parse(atob(t.split('.')[1].replace(/-/g, '+').replace(/_/g, '/'))).role ?? null; }
  catch { return null; }
}

type Quota = { ticker: string; prezzo: number; ieri: number; pct: number; valuta: string; aperto: boolean };

async function quota(ticker: string): Promise<Quota> {
  const u = `https://query1.finance.yahoo.com/v8/finance/chart/${encodeURIComponent(ticker)}?interval=30m&range=1d`;
  const r = await fetch(u, { headers: { 'User-Agent': 'Mozilla/5.0' }, signal: AbortSignal.timeout(12000) });
  if (!r.ok) throw new Error(`Yahoo HTTP ${r.status}`);
  const m = (await r.json())?.chart?.result?.[0]?.meta;
  if (!m) throw new Error('Yahoo: risposta senza dati');
  const prezzo = Number(m.regularMarketPrice);
  const ieri = Number(m.chartPreviousClose ?? m.previousClose);
  if (!(prezzo > 0) || !(ieri > 0)) throw new Error('Yahoo: prezzo mancante');
  const reg = m.currentTradingPeriod?.regular;
  const ora = Date.now() / 1000;
  const aperto = !!reg && ora >= reg.start && ora <= reg.end && Math.abs(ora - Number(m.regularMarketTime)) < 3600;
  return { ticker, prezzo, ieri, pct: (prezzo - ieri) / ieri * 100, valuta: m.currency || 'USD', aperto };
}

const TELEGRAM_BOT_TOKEN = Deno.env.get('TELEGRAM_BOT_TOKEN') ?? '';

const fmt = (n: number, d = 2) => n.toLocaleString('it-IT', { minimumFractionDigits: d, maximumFractionDigits: d });

Deno.serve(async (req) => {
  if (ruolo(req) !== 'service_role') return json({ ok: false, error: 'non autorizzato' }, 401);
  try {
    const url = Deno.env.get('SUPABASE_URL')!;
    const service = Deno.env.get('SUPABASE_SERVICE_ROLE_KEY')!;
    const sb = createClient(url, service);

    const leggi = async (k: string) => {
      const { data } = await sb.from('cm_settings').select('value').eq('key', k).maybeSingle();
      try { return data?.value ? JSON.parse(data.value) : null; } catch { return null; }
    };
    const cfg = await leggi('lotto_rialzi');
    const tickers: string[] = Array.isArray(cfg?.tickers) ? cfg.tickers : [];
    const soglia = Number(cfg?.soglia) > 0 ? Number(cfg.soglia) : SOGLIA_DEFAULT;
    const passo = Number(cfg?.passo) > 0 ? Number(cfg.passo) : PASSO_DEFAULT;
    if (!tickers.length) return json({ ok: true, version: VERSION, nota: 'nessun titolo in cm_settings.lotto_rialzi' });

    const quote: Quota[] = [];
    const errori: Record<string, string> = {};
    for (const t of tickers) {
      try { quote.push(await quota(t)); } catch (e) { errori[t] = (e as Error).message; }
    }
    if (!quote.some((q) => q.aperto)) return json({ ok: true, version: VERSION, nota: 'mercato chiuso', errori });

    const giorno = new Date().toLocaleDateString('en-CA', { timeZone: 'America/New_York' });
    const stato = await leggi('lotto_rialzi_stato');
    const avvisati: Record<string, number> = stato?.giorno === giorno ? (stato.avvisati || {}) : {};
    // Si confronta a un decimale, come lo dice il messaggio: +2,49 non è ancora +2,5.
    const p1 = (x: number) => Math.round(x * 10) / 10;
    const nuovi = quote.filter((q) => q.aperto && p1(q.pct) >= soglia &&
      (!(q.ticker in avvisati) || p1(q.pct) >= p1(avvisati[q.ticker] + passo)));

    const { data: uid } = await sb.rpc('garsal_user_id');
    if (!uid) throw new Error('utente non trovato');
    // Titoli ancora in un dossier: chi non c'è più si salta (venduto).
    const { data: pos, error: ep } = await sb.rpc('fnz_posizioni', { p_user: uid });
    if (ep) throw ep;
    const { data: prod } = await sb.from('fnz_products').select('id,symbol');
    const simbolo = new Map((prod || []).map((p: any) => [p.id, String(p.symbol).toUpperCase()]));
    const posseduti = new Set((pos || []).filter((x: any) => x.scope === 'dossier' && Number(x.qty) > 0)
      .map((x: any) => simbolo.get(x.product_id)).filter(Boolean));
    const venduti = nuovi.filter((q) => !posseduti.has(q.ticker.toUpperCase())).map((q) => q.ticker);
    const daAvvisare = nuovi.filter((q) => posseduti.has(q.ticker.toUpperCase()));

    for (const q of daAvvisare) {
      const titolo = `📈 Rialzo ${q.ticker} +${fmt(q.pct, 1)}%`;
      const corpo = `${q.ticker}: ${fmt(q.prezzo)} ${q.valuta} (+${fmt(q.pct, 1)}% su ieri` +
        (q.ticker in avvisati ? `, era +${fmt(avvisati[q.ticker], 1)}% all'avviso prima)` : ')');
      await notifica(sb, uid as string, q.ticker, titolo, corpo);
      avvisati[q.ticker] = p1(q.pct);
    }
    if (daAvvisare.length) {
      await sb.from('cm_settings').upsert({ key: 'lotto_rialzi_stato', value: JSON.stringify({ giorno, avvisati }) }, { onConflict: 'key' });
      await fetch(`${url}/functions/v1/send-notifications`, {
        method: 'POST', headers: { Authorization: `Bearer ${service}`, 'Content-Type': 'application/json' }, body: '{}',
      }).catch(() => {});
    }
    const esito = { ok: true, version: VERSION, giorno, soglia, passo, avvisati_ora: daAvvisare.map((q) => q.ticker), non_in_portafoglio: venduti,
      quote: quote.map((q) => ({ t: q.ticker, p: q.prezzo, pct: Math.round(q.pct * 100) / 100 })), errori };
    console.log('[lotto-rialzi]', JSON.stringify(esito));
    return json(esito);
  } catch (e) {
    console.error('[lotto-rialzi] errore', e);
    return json({ ok: false, error: (e as Error).message || String(e) }, 500);
  }
});

/** Una riga di coda per canale (Telegram, telefono): la regola 'spese' nasce SPENTA e serve
 *  solo come rule_id, come in sal-sync. Prima toglie gli avvisi precedenti dello stesso titolo. */
async function notifica(sb: any, userId: string, ticker: string, titolo: string, corpo: string) {
  const canali: string[] = [];
  const { data: imp } = await sb.from('cm_user_notification_settings').select('telegram_enabled,telegram_chat_id').eq('user_id', userId).maybeSingle();
  if (imp?.telegram_enabled && imp?.telegram_chat_id) canali.push('telegram');
  const { data: disp } = await sb.from('cm_push_devices').select('platform').eq('user_id', userId).eq('enabled', true);
  if ((disp || []).some((d: any) => d.platform !== 'web')) canali.push('android');

  // Gli avvisi precedenti dello stesso titolo, non ancora sostituiti.
  const { data: vecchi } = await sb.from('cm_notification_queue')
    .select('id, channel, telegram_message_id, metadata')
    .eq('user_id', userId).eq('entity_id', ENTITA).eq('metadata->>lotto_ticker', ticker);
  const daTogliere = (vecchi || []).filter((v: any) => !v.metadata?.sostituita);
  const sostituisce = daTogliere.filter((v: any) => v.channel === 'android').map((v: any) => v.id);
  for (const v of daTogliere) {
    if (v.channel === 'telegram' && v.telegram_message_id && imp?.telegram_chat_id && TELEGRAM_BOT_TOKEN) {
      await fetch(`https://api.telegram.org/bot${TELEGRAM_BOT_TOKEN}/deleteMessage`, {
        method: 'POST', headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ chat_id: imp.telegram_chat_id, message_id: v.telegram_message_id }),
      }).catch(() => {});
    }
    // Una riga ancora da spedire non parte più.
    await sb.from('cm_notification_queue').update({ metadata: { ...v.metadata, sostituita: true } }).eq('id', v.id);
  }
  if (daTogliere.length) {
    await sb.from('cm_notification_queue').update({ status: 'cancelled' })
      .in('id', daTogliere.map((v: any) => v.id)).eq('status', 'pending');
  }

  const adesso = new Date().toISOString();
  const righe = [];
  for (const channel of canali) {
    const { data: regola, error: er } = await sb.from('cm_notification_rules').upsert({
      user_id: userId, app: 'spese', entity_id: ENTITA, entity_type: 'task', channel,
      entity_title: 'Rialzi del lotto da vendere', enabled: false, reminder_presets: { kind: 'lotto_rialzi' }, notification_spec: {},
    }, { onConflict: 'user_id,app,entity_id,channel' }).select('id').single();
    if (er) throw er;
    righe.push({
      rule_id: regola.id, user_id: userId, app: 'spese', entity_id: ENTITA,
      title: titolo, body: corpo, channel, fire_at: adesso, status: 'pending',
      occurrence_id: `${regola.id}:${adesso.slice(0, 10)}:${adesso.slice(11, 16)}:${ticker}`,
      metadata: { telegram_cancel_button: false, lotto_ticker: ticker, ...(channel === 'android' && sostituisce.length ? { sostituisce } : {}) },
    });
  }
  if (righe.length) {
    const { error } = await sb.from('cm_notification_queue').insert(righe);
    if (error) throw error;
  }
}
