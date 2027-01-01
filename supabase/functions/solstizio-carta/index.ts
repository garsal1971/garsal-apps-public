// ============================================================
// solstizio-carta v1.1.0 — la carta del giorno dell'app Solstizio
//
// Chi la chiama: il job pg_cron 'solstizio-carta', ogni ora (solo service role).
// Se la carta di oggi (ora di Roma) c'è già, recupera al più UN giorno mancante degli ultimi
// 7; altrimenti la crea: meteo di Bologna da Open-Meteo, scena da scena.ts, immagine da
// Cloudflare Workers AI (FLUX.2 klein 9B), file nel bucket solstizio-carte, riga in slz_carte.
//
// ⚠️ Piano gratuito di Workers AI: 10.000 neuroni al giorno, una carta ne usa circa 1.400.
//    A quota finita Cloudflare risponde con un errore (4006) e non addebita: si riprova dopo.
// ⚠️ Una carta che c'è non si rifà mai, salvo {"giorno": "AAAA-MM-GG", "forza": true}.
//
// ⚠️ {"prova": "<modello Alibaba>", "giorno"} disegna con Alibaba (stessa chiave di Qwen) UNA
//    immagine in prova/ nel bucket, senza toccare slz_carte: serve a guardarne lo stile. Può costare.
//
// Secrets: CLOUDFLARE_AI_TOKEN (permesso Workers AI), CLOUDFLARE_ACCOUNT_ID, DASHSCOPE_API_KEY.
// ============================================================

import { createClient } from 'npm:@supabase/supabase-js@2';
import { giornoRoma, isoDi, type Meteo, numeroGiorno, scena } from './scena.ts';

const VERSION = '1.1.0';
const DAL = '2027-01-01';
const BUCKET = 'solstizio-carte';
const MODELLO = '@cf/black-forest-labs/flux-2-klein-9b';
const MAX_TENTATIVI = 8;   // per giorno: un prompt rifiutato non deve consumare la quota all'infinito

const json = (b: unknown, s = 200) => new Response(JSON.stringify(b), { status: s, headers: { 'Content-Type': 'application/json' } });

function ruolo(req: Request): string | null {
  const t = (req.headers.get('Authorization') || '').replace(/^Bearer\s+/i, '');
  try { return JSON.parse(atob(t.split('.')[1].replace(/-/g, '+').replace(/_/g, '/'))).role ?? null; }
  catch { return null; }
}

async function meteoDi(giorno: string): Promise<Meteo> {
  const u = 'https://api.open-meteo.com/v1/forecast?latitude=44.4949&longitude=11.3426&timezone=Europe%2FRome&past_days=8&forecast_days=2' +
    '&daily=weather_code,temperature_2m_min,temperature_2m_max,temperature_2m_mean,cloud_cover_mean,snowfall_sum';
  const r = await fetch(u, { signal: AbortSignal.timeout(15000) });
  if (!r.ok) throw new Error(`Open-Meteo HTTP ${r.status}`);
  const d = (await r.json()).daily, i = d.time.indexOf(giorno);
  if (i < 0) throw new Error('Open-Meteo: giorno non coperto');
  const v = (k: string) => (d[k]?.[i] ?? null) as number | null;
  return { codice: v('weather_code'), min: v('temperature_2m_min'), max: v('temperature_2m_max'), media: v('temperature_2m_mean'), nuvole: v('cloud_cover_mean'), neve: v('snowfall_sum') };
}

async function disegna(prompt: string, seme: number): Promise<Uint8Array> {
  const token = Deno.env.get('CLOUDFLARE_AI_TOKEN'), account = Deno.env.get('CLOUDFLARE_ACCOUNT_ID');
  if (!token || !account) throw new Error('mancano i Secrets CLOUDFLARE_AI_TOKEN / CLOUDFLARE_ACCOUNT_ID');
  const f = new FormData();
  f.append('prompt', prompt); f.append('width', '832'); f.append('height', '1248'); f.append('seed', String(seme));
  const r = await fetch(`https://api.cloudflare.com/client/v4/accounts/${account.trim()}/ai/run/${MODELLO}`,
    { method: 'POST', headers: { Authorization: `Bearer ${token.trim()}` }, body: f, signal: AbortSignal.timeout(90000) });
  const j = await r.json().catch(() => null);
  const img = j?.result?.image;
  if (!img) {
    const e = new Error(`Workers AI HTTP ${r.status}: ${j?.errors?.[0]?.message ?? 'risposta senza immagine'}`);
    // Quota finita o accesso negato non sono colpa del prompt: non consumano un tentativo.
    (e as Error & { esterno?: boolean }).esterno = j?.errors?.[0]?.code === 4006 || [401, 403, 429].includes(r.status) || r.status >= 500;
    throw e;
  }
  return Uint8Array.from(atob(img), (c) => c.charCodeAt(0));
}

// Alibaba Model Studio: la chiamata è sincrona e torna un indirizzo temporaneo, da scaricare subito.
async function disegnaAlibaba(modello: string, prompt: string, seme: number): Promise<{ img: Uint8Array; tipo: string }> {
  const chiave = Deno.env.get('DASHSCOPE_API_KEY');
  if (!chiave) throw new Error('manca il Secret DASHSCOPE_API_KEY');
  const base = new URL(Deno.env.get('DASHSCOPE_BASE_URL') || 'https://dashscope-intl.aliyuncs.com').origin;
  const r = await fetch(`${base}/api/v1/services/aigc/multimodal-generation/generation`, {
    method: 'POST', headers: { Authorization: `Bearer ${chiave.trim()}`, 'Content-Type': 'application/json' },
    body: JSON.stringify({
      model: modello,
      input: { messages: [{ role: 'user', content: [{ text: prompt }] }] },
      parameters: { size: '832*1248', prompt_extend: false, seed: seme % 2147483647 },
    }),
    signal: AbortSignal.timeout(110000),
  });
  const j = await r.json().catch(() => null);
  const url = j?.output?.choices?.[0]?.message?.content?.find((c: { image?: string }) => c.image)?.image;
  if (!url) throw new Error(`Alibaba HTTP ${r.status}: ${j?.code ?? ''} ${j?.message ?? 'risposta senza immagine'}`);
  const f = await fetch(url, { signal: AbortSignal.timeout(30000) });
  if (!f.ok) throw new Error(`Alibaba, immagine: HTTP ${f.status}`);
  return { img: new Uint8Array(await f.arrayBuffer()), tipo: (f.headers.get('content-type') || 'image/png').split(';')[0] };
}

Deno.serve(async (req) => {
  if (ruolo(req) !== 'service_role') return json({ ok: false, error: 'non autorizzato' }, 401);
  let giorno = '';
  try {
    const sb = createClient(Deno.env.get('SUPABASE_URL')!, Deno.env.get('SUPABASE_SERVICE_ROLE_KEY')!);
    const body = await req.json().catch(() => ({})) as { giorno?: string; forza?: boolean; prova?: string };
    const oggi = giornoRoma(new Date());
    if (body.prova) {
      if (!/^[a-z0-9.-]+$/.test(body.prova) || !/^\d{4}-\d{2}-\d{2}$/.test(body.giorno ?? '')) return json({ ok: false, error: 'prova non valida' }, 400);
      giorno = body.giorno!;
      const s = scena(giorno, await meteoDi(giorno));
      const { img, tipo } = await disegnaAlibaba(body.prova, s.prompt, s.seme);
      const percorso = `prova/${giorno}-${body.prova}-${Date.now().toString(36)}.${tipo === 'image/jpeg' ? 'jpg' : 'png'}`;
      const { error: ep } = await sb.storage.from(BUCKET).upload(percorso, img, { contentType: tipo });
      if (ep) throw new Error(`Storage: ${ep.message}`);
      return json({ ok: true, version: VERSION, prova: body.prova, giorno, luogo: s.luogo, percorso, byte: img.length, lunghezza_prompt: s.prompt.length });
    }
    if (body.giorno && (!/^\d{4}-\d{2}-\d{2}$/.test(body.giorno) || body.giorno > oggi)) return json({ ok: false, error: 'giorno non valido' }, 400);
    const candidati = body.giorno ? [body.giorno] : [...Array(8)].map((_, i) => isoDi(numeroGiorno(oggi) - i)).filter((d) => d >= DAL);
    if (!candidati.length) return json({ ok: true, version: VERSION, nota: `si comincia il ${DAL}` });

    const { data: righe, error } = await sb.from('slz_carte').select('giorno,percorso,tentativi').in('giorno', candidati);
    if (error) throw new Error(error.message);
    const riga = (d: string) => (righe ?? []).find((r) => r.giorno === d);
    giorno = candidati.find((d) => body.forza || (!riga(d)?.percorso && (riga(d)?.tentativi ?? 0) < MAX_TENTATIVI)) ?? '';
    if (!giorno) return json({ ok: true, version: VERSION, nota: 'niente da fare' });

    let meteo: Meteo | null = null;
    try { meteo = await meteoDi(giorno); } catch (e) {
      // Senza meteo si aspetta fino alle 6; poi meglio una carta senza tempo che nessuna carta.
      const ora = Number(new Intl.DateTimeFormat('en-GB', { timeZone: 'Europe/Rome', hour: '2-digit', hour12: false }).format(new Date()));
      if (giorno === oggi && ora < 6 && !body.forza) return json({ ok: false, giorno, error: `${(e as Error).message}: riprovo fra un'ora` });
    }
    const tentativi = riga(giorno)?.tentativi ?? 0;
    const s = scena(giorno, meteo ?? { codice: null, min: null, max: null, media: null, nuvole: null, neve: null });
    const base = { giorno, luogo: s.luogo, didascalia: s.didascalia, meteo, prompt: s.prompt, modello: MODELLO };
    let img: Uint8Array;
    // Ogni nuovo tentativo cambia seme: rifare lo stesso darebbe la stessa immagine.
    try { img = await disegna(s.prompt, s.seme + (body.forza ? Date.now() % 100000 : tentativi)); }
    catch (e) {
      if (!(e as { esterno?: boolean }).esterno && !riga(giorno)?.percorso) await sb.from('slz_carte').upsert({ ...base, tentativi: tentativi + 1 });
      throw e;
    }
    // Il nome cambia a ogni disegno: i telefoni tengono le immagini in copia per nome.
    const percorso = `${giorno.slice(0, 4)}/${giorno}-${Date.now().toString(36)}.jpg`;
    const { error: eu } = await sb.storage.from(BUCKET).upload(percorso, img, { contentType: 'image/jpeg', cacheControl: '31536000' });
    if (eu) throw new Error(`Storage: ${eu.message}`);
    const { error: er } = await sb.from('slz_carte').upsert({ ...base, percorso, tentativi: tentativi + 1, creata_il: new Date().toISOString() });
    if (er) { await sb.storage.from(BUCKET).remove([percorso]); throw new Error(er.message); }
    const vecchio = riga(giorno)?.percorso;
    if (vecchio) await sb.storage.from(BUCKET).remove([vecchio]);
    return json({ ok: true, version: VERSION, giorno, luogo: s.luogo, didascalia: s.didascalia, percorso, byte: img.length });
  } catch (e) {
    console.error(giorno, e);
    return json({ ok: false, version: VERSION, giorno, error: (e as Error).message }, 500);
  }
});
