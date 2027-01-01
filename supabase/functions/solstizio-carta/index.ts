// ============================================================
// solstizio-carta v1.3.2 — la carta del giorno dell'app Solstizio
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
// ⚠️ Se Cloudflare rifiuta disegna ALIBABA (Z-Image, stessa chiave di Qwen), che può costare circa
//    1,5 centesimi: al più UNA sua carta al giorno, e mai più di 3 tentativi per carta.
// ⚠️ Un'immagine in pronte/<giorno>.* nel bucket è la prima riserva: si usa se Cloudflare rifiuta,
//    prima di Alibaba, e non costa niente. Ce la mette {"pronta": "prova/…", "giorno"}.
//    Con "fissa": true va in fisse/<giorno>.*: quel giorno esce lei, senza chiedere a nessuna IA.
// ⚠️ Le riserve aspettano la mezzanotte UTC (l'una a Roma, le due d'estate): è lì che la quota di
//    Cloudflare riparte, e prima il suo rifiuto riguarda ancora la quota di ieri.
// ⚠️ {"prova": "<modello Alibaba>", "giorno"} disegna con Alibaba (stessa chiave di Qwen) UNA
//    immagine in prova/ nel bucket, senza toccare slz_carte: serve a guardarne lo stile. Può costare.
//    Con {"prova": "cloudflare"} la disegna Cloudflare (gratis): dice anche se la quota è sbloccata.
//
// Secrets: CLOUDFLARE_AI_TOKEN (permesso Workers AI), CLOUDFLARE_ACCOUNT_ID, DASHSCOPE_API_KEY.
// ============================================================

import { createClient } from 'npm:@supabase/supabase-js@2';
import jpeg from 'npm:jpeg-js@0.4.4';
import UPNG from 'npm:upng-js@2.1.0';
import { giornoRoma, isoDi, type Meteo, numeroGiorno, scena } from './scena.ts';

const VERSION = '1.3.2';
const DAL = '2027-01-01';
const BUCKET = 'solstizio-carte';
const MODELLO = '@cf/black-forest-labs/flux-2-klein-9b';
const ALIBABA = 'z-image-turbo';
const MAX_ALIBABA = 3;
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
  if (!url) {
    const e = new Error(`Alibaba HTTP ${r.status}: ${j?.code ?? ''} ${j?.message ?? 'risposta senza immagine'}`);
    (e as Error & { esterno?: boolean }).esterno = [401, 403, 429].includes(r.status) || r.status >= 500 || j?.code === 'Arrearage';
    throw e;
  }
  const f = await fetch(url, { signal: AbortSignal.timeout(30000) });
  if (!f.ok) throw new Error(`Alibaba, immagine: HTTP ${f.status}`);
  return inJpeg(new Uint8Array(await f.arrayBuffer()));
}

// Alibaba dà PNG da 2 MB: in JPEG sono 0,4, e lo spazio del bucket è contato.
function inJpeg(img: Uint8Array): { img: Uint8Array; tipo: string } {
  if (img[0] !== 0x89) return { img, tipo: 'image/jpeg' };
  try {
    const p = UPNG.decode(img.slice().buffer);
    const o = jpeg.encode({ data: new Uint8Array(UPNG.toRGBA8(p)[0]), width: p.width, height: p.height }, 88);
    return { img: new Uint8Array(o.data), tipo: 'image/jpeg' };
  } catch (e) { console.error('conversione in JPEG', e); return { img, tipo: 'image/png' }; }
}

Deno.serve(async (req) => {
  if (ruolo(req) !== 'service_role') return json({ ok: false, error: 'non autorizzato' }, 401);
  let giorno = '';
  try {
    const sb = createClient(Deno.env.get('SUPABASE_URL')!, Deno.env.get('SUPABASE_SERVICE_ROLE_KEY')!);
    const body = await req.json().catch(() => ({})) as { giorno?: string; forza?: boolean; prova?: string; pronta?: string; fissa?: boolean };
    const oggi = giornoRoma(new Date());
    if (body.prova) {
      if (!/^[a-z0-9.-]+$/.test(body.prova) || !/^\d{4}-\d{2}-\d{2}$/.test(body.giorno ?? '')) return json({ ok: false, error: 'prova non valida' }, 400);
      giorno = body.giorno!;
      const s = scena(giorno, await meteoDi(giorno));
      const cf = body.prova === 'cloudflare';
      const { img, tipo } = cf ? { img: await disegna(s.prompt, s.seme), tipo: 'image/jpeg' } : await disegnaAlibaba(body.prova, s.corto, s.seme);
      const percorso = `prova/${giorno}-${body.prova}-${Date.now().toString(36)}.${tipo === 'image/jpeg' ? 'jpg' : 'png'}`;
      const { error: ep } = await sb.storage.from(BUCKET).upload(percorso, img, { contentType: tipo });
      if (ep) throw new Error(`Storage: ${ep.message}`);
      return json({ ok: true, version: VERSION, prova: body.prova, giorno, luogo: s.luogo, percorso, byte: img.length, lunghezza_prompt: (cf ? s.prompt : s.corto).length });
    }
    if (body.pronta) {
      if (!/^prova\/[\w.-]+$/.test(body.pronta) || !/^\d{4}-\d{2}-\d{2}$/.test(body.giorno ?? '')) return json({ ok: false, error: 'pronta non valida' }, 400);
      const { data: f, error: ef } = await sb.storage.from(BUCKET).download(body.pronta);
      if (ef || !f) throw new Error(`Storage: ${ef?.message ?? 'file mancante'}`);
      const { img, tipo } = inJpeg(new Uint8Array(await f.arrayBuffer()));
      const percorso = `${body.fissa === true ? 'fisse' : 'pronte'}/${body.giorno}.${tipo === 'image/jpeg' ? 'jpg' : 'png'}`;
      const { error: ep } = await sb.storage.from(BUCKET).upload(percorso, img, { contentType: tipo, upsert: true });
      if (ep) throw new Error(`Storage: ${ep.message}`);
      return json({ ok: true, version: VERSION, percorso, byte: img.length });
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
    let img: Uint8Array | null = null, tipo = 'image/jpeg';
    const messaDaParte = async (dove: 'fisse' | 'pronte') => {
      const { data: l, error: el } = await sb.storage.from(BUCKET).list(dove, { search: giorno });
      if (el) throw new Error(`Storage: ${el.message}`);
      if (!l?.length) return;
      const { data: f, error: ef } = await sb.storage.from(BUCKET).download(`${dove}/${l[0].name}`);
      if (ef || !f) throw new Error(`Storage: ${ef?.message ?? 'file mancante'}`);
      img = new Uint8Array(await f.arrayBuffer()); tipo = l[0].name.endsWith('.png') ? 'image/png' : 'image/jpeg'; base.modello = 'pronta';
    };
    // Se la fissa c'è ma non si legge ci si ferma e si riprova fra un'ora: non deve uscirne un'altra.
    if (!body.forza) await messaDaParte('fisse');
    if (!img) {
      // Ogni nuovo tentativo cambia seme: rifare lo stesso darebbe la stessa immagine.
      const seme = s.seme + (body.forza ? Date.now() % 100000 : tentativi);
      try { img = await disegna(s.prompt, seme); }
      catch (e1) {
        let esterno = !!(e1 as { esterno?: boolean }).esterno, motivo = (e1 as Error).message;
        const attesa = !body.forza && new Date().toISOString().slice(0, 10) < giorno;
        if (!attesa && !body.forza) {
          try { await messaDaParte('pronte'); } catch (e) { console.error(giorno, e); }
        }
        const { data: sue, error: es } = await sb.from('slz_carte').select('creata_il').eq('modello', ALIBABA).not('percorso', 'is', null).order('creata_il', { ascending: false }).limit(1);
        const gia = !!es || (!!sue?.length && giornoRoma(new Date(sue[0].creata_il)) === oggi);
        if (attesa) motivo += ' | riserve: si aspetta la quota nuova di Cloudflare';
        else if (img) console.log(giorno, 'uso la pronta:', motivo);
        else if (gia) motivo += ' | Alibaba: una carta al giorno, già fatta';
        else if (tentativi >= MAX_ALIBABA) motivo += ' | Alibaba: tentativi finiti';
        else {
          try {
            ({ img, tipo } = await disegnaAlibaba(ALIBABA, s.corto, seme));
            base.modello = ALIBABA; base.prompt = s.corto;
            // L'immagine è già pagata: il tentativo si conta prima, o un guasto qui sotto la rifarebbe ogni ora.
            await sb.from('slz_carte').upsert({ ...base, tentativi: tentativi + 1 });
          } catch (e2) { motivo += ` | ${(e2 as Error).message}`; esterno = esterno && !!(e2 as { esterno?: boolean }).esterno; }
        }
        if (!img) {
          if (!esterno && !riga(giorno)?.percorso) await sb.from('slz_carte').upsert({ ...base, tentativi: tentativi + 1 });
          throw new Error(motivo);
        }
      }
    }
    // Il nome cambia a ogni disegno: i telefoni tengono le immagini in copia per nome.
    const percorso = `${giorno.slice(0, 4)}/${giorno}-${Date.now().toString(36)}.${tipo === 'image/png' ? 'png' : 'jpg'}`;
    const { error: eu } = await sb.storage.from(BUCKET).upload(percorso, img, { contentType: tipo, cacheControl: '31536000' });
    if (eu) throw new Error(`Storage: ${eu.message}`);
    const { error: er } = await sb.from('slz_carte').upsert({ ...base, percorso, tentativi: tentativi + 1, creata_il: new Date().toISOString() });
    if (er) { await sb.storage.from(BUCKET).remove([percorso]); throw new Error(er.message); }
    const vecchio = riga(giorno)?.percorso;
    if (vecchio) await sb.storage.from(BUCKET).remove([vecchio]);
    return json({ ok: true, version: VERSION, giorno, luogo: s.luogo, didascalia: s.didascalia, modello: base.modello, percorso, byte: img.length });
  } catch (e) {
    console.error(giorno, e);
    return json({ ok: false, version: VERSION, giorno, error: (e as Error).message }, 500);
  }
});
