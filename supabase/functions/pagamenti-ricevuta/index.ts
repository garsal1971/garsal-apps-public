// Supabase Edge Function: la copia della ricevuta di un pagamento letto da Gmail.
//
// La chiama l'attività programmata del sabato («Pagamenti da Gmail»), che non ha un login:
// si presenta col token di `pag_chiavi` (come Scorte Amazon con `amz_chiavi`). La funzione
// chiede al database di chi è il token (`pag__utente`, eseguibile dal solo service role),
// salva il file nel bucket PRIVATO `pagamenti-ricevute` in `<user_id>/<mail_id>/<nome>` e
// scrive `ricevuta_path` sulla riga di `fnz_pagamenti` con quel mail_id.
//
// ⚠️ Il percorso non arriva dal client: lo compone la funzione dall'utente del token, così un
// token non scrive mai nella cartella di un altro.
//
// POST JSON (Authorization: Bearer <anon key>):
//   { token, mail_id, nome, tipo, dati (base64) }  → { ok, path }        (azione assente o 'ricevuta')
//   { token, azione: 'inserisci', pagamenti: [ {mail_id, oggetto, …} ] } → { ok, inseriti: [mail_id] }
//   { token, azione: 'stato', stato: {ultimo_giro, arretrato_fino, arretrato_finito} } → { ok, stato }
//
// ⚠️ 'inserisci' e 'stato' esistono perché il connettore Supabase chiede una conferma a mano
// per ogni INSERT/UPDATE fatto con execute_sql, e l'attività programmata gira da sola. Le letture
// restano a execute_sql (non chiedono niente). 'inserisci' è un insert che IGNORA i doppioni su
// (user_id, mail_id), come l'ON CONFLICT DO NOTHING di prima; le colonne ammesse sono in COLONNE
// e l'utente lo decide il token, mai il client. 'stato' scrive la chiave `pag_gmail` di cm_settings
// (che non ha user_id: è di Salvatore, come tutte le sue chiavi).
//
// v1.1.0 — 2026-12-05 (azioni 'inserisci' e 'stato')
// v1.0.0 — 2026-12-04

const corsHeaders = {
  'Access-Control-Allow-Origin': '*',
  'Access-Control-Allow-Headers': 'authorization, x-client-info, apikey, content-type',
  'Access-Control-Allow-Methods': 'POST, OPTIONS',
};

const SUPABASE_URL = Deno.env.get('SUPABASE_URL')!;
const SERVICE_KEY  = Deno.env.get('SUPABASE_SERVICE_ROLE_KEY')!;
const BUCKET       = 'pagamenti-ricevute';
const MAX_BYTES    = 15 * 1024 * 1024;
const TIPI_OK      = ['application/pdf', 'image/jpeg', 'image/png', 'image/webp', 'text/plain', 'text/html'];

const json = (body: unknown, status = 200) =>
  new Response(JSON.stringify(body), {
    status, headers: { ...corsHeaders, 'Content-Type': 'application/json' },
  });
const ko = (error: string, status = 400) => json({ ok: false, error }, status);

const svc = { apikey: SERVICE_KEY, Authorization: `Bearer ${SERVICE_KEY}` };

async function rpc(nome: string, params: Record<string, unknown>) {
  const res = await fetch(`${SUPABASE_URL}/rest/v1/rpc/${nome}`, {
    method: 'POST',
    headers: { ...svc, 'Content-Type': 'application/json' },
    body: JSON.stringify(params),
  });
  if (!res.ok) throw new Error(`RPC ${nome}: HTTP ${res.status}`);
  return await res.json();
}

/** Il bucket c'è? Se la migration non è riuscita a crearlo, lo si crea qui, privato. */
async function assicuraBucket() {
  const testa = await fetch(`${SUPABASE_URL}/storage/v1/bucket/${BUCKET}`, { headers: svc });
  if (testa.ok) return;
  await fetch(`${SUPABASE_URL}/storage/v1/bucket`, {
    method: 'POST',
    headers: { ...svc, 'Content-Type': 'application/json' },
    body: JSON.stringify({ id: BUCKET, name: BUCKET, public: false, file_size_limit: MAX_BYTES }),
  });
}

function daBase64(b64: string): Uint8Array {
  const pulito = (b64.includes(',') ? b64.slice(b64.indexOf(',') + 1) : b64)
    .replace(/\s+/g, '').replace(/-/g, '+').replace(/_/g, '/');
  const bin = atob(pulito);
  const out = new Uint8Array(bin.length);
  for (let i = 0; i < bin.length; i++) out[i] = bin.charCodeAt(i);
  return out;
}

/** Un nome di file che non esce dalla cartella e non rompe l'URL. */
function nomePulito(nome: string, tipo: string): string {
  const base = nome.normalize('NFKD').replace(/[^\w.\-]+/g, '_').replace(/^\.+/, '').slice(-120);
  if (base) return base;
  const est = tipo === 'application/pdf' ? 'pdf' : tipo.startsWith('image/') ? tipo.slice(6) : tipo === 'text/html' ? 'html' : 'txt';
  return `ricevuta.${est}`;
}

// Le colonne di fnz_pagamenti che l'attività può scrivere. user_id lo mette la funzione.
const COLONNE = ['mail_id', 'oggetto', 'beneficiario', 'importo', 'valuta', 'data_pagamento', 'data_scadenza',
  'metodo', 'tipo', 'stato', 'mail_oggetto', 'mail_mittente', 'mail_data', 'note'];
const MAX_RIGHE = 300;

async function inserisci(user: string, elenco: unknown) {
  if (!Array.isArray(elenco) || elenco.length === 0) return ko('pagamenti: serve un elenco non vuoto');
  if (elenco.length > MAX_RIGHE) return ko(`pagamenti: al massimo ${MAX_RIGHE} per chiamata`);
  const righe: Record<string, unknown>[] = [];
  for (const [i, x] of elenco.entries()) {
    if (!x || typeof x !== 'object') return ko(`pagamenti[${i}]: non è un oggetto`);
    const r: Record<string, unknown> = { user_id: user };
    // Tutte le chiavi su tutte le righe: PostgREST le vuole uguali in un insert multiplo.
    for (const c of COLONNE) r[c] = (x as Record<string, unknown>)[c] ?? null;
    if (!r.mail_id || !/^[\w\-]+$/.test(String(r.mail_id))) return ko(`pagamenti[${i}]: mail_id mancante o non valido`);
    if (!String(r.oggetto ?? '').trim()) return ko(`pagamenti[${i}]: oggetto mancante`);
    if (r.valuta == null) r.valuta = 'EUR';
    if (r.tipo == null) r.tipo = 'ricevuta';
    if (r.stato == null) r.stato = 'pagato';
    righe.push(r);
  }
  const res = await fetch(`${SUPABASE_URL}/rest/v1/fnz_pagamenti?on_conflict=user_id,mail_id&select=mail_id`, {
    method: 'POST',
    headers: { ...svc, 'Content-Type': 'application/json', Prefer: 'resolution=ignore-duplicates,return=representation' },
    body: JSON.stringify(righe),
  });
  if (!res.ok) return ko(`Insert: HTTP ${res.status} ${await res.text()}`, 502);
  const fatte = await res.json();
  return json({ ok: true, inseriti: (Array.isArray(fatte) ? fatte : []).map((r: { mail_id: string }) => r.mail_id) });
}

async function scriviStato(stato: unknown) {
  if (!stato || typeof stato !== 'object') return ko('stato: serve un oggetto');
  const s = stato as Record<string, unknown>;
  const data = (v: unknown) => v == null ? null : (/^\d{4}-\d{2}-\d{2}$/.test(String(v)) ? String(v) : undefined);
  const valore = {
    ultimo_giro: data(s.ultimo_giro),
    arretrato_fino: data(s.arretrato_fino),
    arretrato_finito: s.arretrato_finito === true,
  };
  if (valore.ultimo_giro === undefined || valore.arretrato_fino === undefined) return ko('stato: date in formato AAAA-MM-GG');
  const res = await fetch(`${SUPABASE_URL}/rest/v1/cm_settings?on_conflict=key`, {
    method: 'POST',
    headers: { ...svc, 'Content-Type': 'application/json', Prefer: 'resolution=merge-duplicates,return=minimal' },
    body: JSON.stringify({ key: 'pag_gmail', value: JSON.stringify(valore) }),
  });
  if (!res.ok) return ko(`cm_settings: HTTP ${res.status} ${await res.text()}`, 502);
  return json({ ok: true, stato: valore });
}

Deno.serve(async (req) => {
  if (req.method === 'OPTIONS') return new Response('ok', { headers: corsHeaders });
  if (req.method !== 'POST')    return ko('Solo POST', 405);

  let body: Record<string, unknown>;
  try { body = await req.json(); } catch { return ko('JSON non valido'); }

  const token  = String(body.token ?? '').trim();
  const azione = String(body.azione ?? 'ricevuta');
  if (azione === 'inserisci' || azione === 'stato') {
    if (!token) return ko('Token mancante', 401);
    try {
      const user = await rpc('pag__utente', { p_token: token });
      if (!user) return ko('Token non valido', 401);
      return azione === 'inserisci' ? await inserisci(String(user), body.pagamenti) : await scriviStato(body.stato);
    } catch (e) {
      return ko(String((e as Error)?.message ?? e), 500);
    }
  }
  if (azione !== 'ricevuta') return ko(`Azione sconosciuta: ${azione}`);

  const mailId = String(body.mail_id ?? '').trim();
  const tipo   = String(body.tipo ?? 'application/pdf').split(';')[0].trim().toLowerCase();
  if (!token)  return ko('Token mancante', 401);
  if (!mailId || !/^[\w\-]+$/.test(mailId)) return ko('mail_id mancante o non valido');
  if (!TIPI_OK.includes(tipo)) return ko(`Tipo di file non ammesso: ${tipo}`);

  try {
    const user = await rpc('pag__utente', { p_token: token });
    if (!user) return ko('Token non valido', 401);

    // La riga deve esserci già: la ricevuta segue il pagamento, non lo crea.
    const riga = await fetch(
      `${SUPABASE_URL}/rest/v1/fnz_pagamenti?select=id&user_id=eq.${user}&mail_id=eq.${encodeURIComponent(mailId)}`,
      { headers: svc },
    );
    const righe = riga.ok ? await riga.json() : [];
    if (!Array.isArray(righe) || righe.length === 0) return ko('Nessun pagamento con quel mail_id', 404);

    let bytes: Uint8Array;
    try { bytes = daBase64(String(body.dati ?? '')); } catch { return ko('File illeggibile (base64)'); }
    if (bytes.length === 0)       return ko('File vuoto');
    if (bytes.length > MAX_BYTES) return ko('File troppo grande');

    await assicuraBucket();

    const path = `${user}/${mailId}/${nomePulito(String(body.nome ?? ''), tipo)}`;
    const up = await fetch(`${SUPABASE_URL}/storage/v1/object/${BUCKET}/${path}`, {
      method: 'POST',
      headers: { ...svc, 'Content-Type': tipo, 'x-upsert': 'true' },
      body: bytes,
    });
    if (!up.ok) return ko(`Storage: HTTP ${up.status} ${await up.text()}`, 502);

    const agg = await fetch(
      `${SUPABASE_URL}/rest/v1/fnz_pagamenti?user_id=eq.${user}&mail_id=eq.${encodeURIComponent(mailId)}`,
      {
        method: 'PATCH',
        headers: { ...svc, 'Content-Type': 'application/json', Prefer: 'return=minimal' },
        body: JSON.stringify({ ricevuta_path: path, updated_at: new Date().toISOString() }),
      },
    );
    if (!agg.ok) return ko(`Aggiornamento riga: HTTP ${agg.status}`, 502);

    return json({ ok: true, path, bytes: bytes.length });
  } catch (e) {
    return ko(String((e as Error)?.message ?? e), 500);
  }
});
