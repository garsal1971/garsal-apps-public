// Supabase Edge Function: registra un alimento nel catalogo (al_foods) e, se chiesto,
// una riga nel diario (al_log). La chiama Claude dalla chat, quando Salvatore manda la
// foto di un'etichetta o una descrizione: il connettore Supabase chiede una conferma a
// mano per ogni INSERT, questa no. Si presenta col token di `al_chiavi` (come
// `pagamenti-ricevuta` con `pag_chiavi`); l'utente lo decide il token, mai il client.
//
// POST JSON (Authorization: Bearer <anon key>):
//   { token, azione: 'cerca', testo }  → { ok, alimenti: [...] }
//   { token, azione: 'registra', alimento: {...}, diario?: { grammi?, pasto?, giorno? } }
//      → { ok, alimento: {id, name, nuovo}, diario: {id, giorno, pasto, grammi, kcal} | null, target }
//   { token, azione: 'conto', giorno? }  → { ok, giorno, target, congelato, mangiate, restano, righe }
//
// ⚠️ L'alimento si RIUSA se c'è già (stesso codice a barre, o stesso nome senza badare a
// maiuscole e spazi): non si sovrascrive, perché quello in catalogo può essere stato
// corretto a mano. Si aggiorna solo con `aggiorna: true`.
// ⚠️ La riga del diario porta i valori COPIATI dall'alimento (come fa l'app), e subito
// dopo si fissa il target del giorno (al_days) con al_congela_giorno_per: la stessa regola
// dell'app, che lo fissa alla prima riga del giorno. Il conto lo dà al_conto_per.
// ⚠️ «Oggi» è il giorno di Roma, non di UTC.
//
// verify_jwt = false (config.toml): il gateway rifiuta la chiave anon legacy, e chi chiama
// si riconosce dal token di al_chiavi.
//
// v1.1.1 — 2026-12-06 ('conto' fissa un giorno con righe e senza target)
// v1.1.0 — 2026-12-06 (target fissato dopo la riga; azione 'conto')
// v1.0.1 — 2026-12-06 (verify_jwt spento)
// v1.0.0 — 2026-12-06

const corsHeaders = {
  'Access-Control-Allow-Origin': '*',
  'Access-Control-Allow-Headers': 'authorization, x-client-info, apikey, content-type',
  'Access-Control-Allow-Methods': 'POST, OPTIONS',
};

const SUPABASE_URL = Deno.env.get('SUPABASE_URL')!;
const SERVICE_KEY  = Deno.env.get('SUPABASE_SERVICE_ROLE_KEY')!;
const svc = { apikey: SERVICE_KEY, Authorization: `Bearer ${SERVICE_KEY}` };

const json = (body: unknown, status = 200) =>
  new Response(JSON.stringify(body), { status, headers: { ...corsHeaders, 'Content-Type': 'application/json' } });
const ko = (error: string, status = 400) => json({ ok: false, error }, status);

// Lo specchio del CHECK di al_log.meal.
const PASTI = ['colazione', 'spuntino_mattina', 'pranzo', 'spuntino_pomeriggio', 'cena', 'fuori_pasto'];
const NUMERI = ['kcal_100g', 'proteins_100g', 'fat_100g', 'sat_fat_100g', 'carbs_100g', 'sugars_100g', 'fiber_100g', 'salt_100g'];

async function rest(path: string, init: RequestInit = {}) {
  const res = await fetch(`${SUPABASE_URL}/rest/v1/${path}`, {
    ...init,
    headers: { ...svc, 'Content-Type': 'application/json', ...(init.headers ?? {}) },
  });
  const testo = await res.text();
  if (!res.ok) throw new Error(`${path.split('?')[0]}: HTTP ${res.status} ${testo}`);
  return testo ? JSON.parse(testo) : null;
}

async function rpc(nome: string, args: Record<string, unknown>) {
  return await rest(`rpc/${nome}`, { method: 'POST', body: JSON.stringify(args) });
}

function oggiRoma(): string {
  return new Intl.DateTimeFormat('en-CA', { timeZone: 'Europe/Rome' }).format(new Date());
}

/** Numero o null: una casella che manca non vale zero. */
function num(v: unknown): number | null | undefined {
  if (v == null || v === '') return null;
  const n = typeof v === 'number' ? v : Number(String(v).replace(',', '.'));
  return Number.isFinite(n) && n >= 0 ? n : undefined;
}

const norm = (s: string) => s.normalize('NFKC').toLowerCase().replace(/\s+/g, ' ').trim();

async function cerca(user: string, testo: unknown) {
  const t = String(testo ?? '').trim();
  if (!t) return ko('testo mancante');
  const filtro = encodeURIComponent(`*${t.replace(/[*,()]/g, ' ')}*`);
  const righe = await rest(
    `al_foods?select=id,name,brand,barcode,kcal_100g,proteins_100g,default_grams,portion_label,unit,verified&user_id=eq.${user}&or=(name.ilike.${filtro},brand.ilike.${filtro},barcode.eq.${encodeURIComponent(t)})&order=times_used.desc&limit=20`,
  );
  return json({ ok: true, alimenti: righe });
}

async function registra(user: string, body: Record<string, unknown>) {
  const a = (body.alimento ?? {}) as Record<string, unknown>;
  const nome = String(a.name ?? '').trim();
  if (!nome) return ko('alimento.name mancante');
  const riga: Record<string, unknown> = {
    user_id: user,
    name: nome,
    brand: String(a.brand ?? '').trim() || null,
    barcode: String(a.barcode ?? '').replace(/\D/g, '') || null,
    source: 'manuale',
    unit: a.unit === 'ml' ? 'ml' : 'g',
    portion_label: String(a.portion_label ?? '').trim() || null,
    portion_label_plural: String(a.portion_label_plural ?? '').trim() || null,
    verified: a.verified === true,
  };
  for (const c of [...NUMERI, 'default_grams']) {
    const n = num(a[c]);
    if (n === undefined) return ko(`alimento.${c}: non è un numero valido`);
    riga[c] = n;
  }
  if (riga.kcal_100g == null) return ko('alimento.kcal_100g mancante');
  if ((riga.kcal_100g as number) > 900) return ko('alimento.kcal_100g oltre 900: valori per porzione invece che per 100?');

  // C'è già?
  const esistenti: Record<string, unknown>[] = await rest(
    `al_foods?select=*&user_id=eq.${user}` + (riga.barcode ? `&barcode=eq.${riga.barcode}` : ''),
  );
  let cibo = riga.barcode
    ? esistenti[0]
    : esistenti.find((r) => norm(String(r.name)) === norm(nome));
  let nuovo = false;
  if (!cibo) {
    [cibo] = await rest('al_foods?select=*', { method: 'POST', headers: { Prefer: 'return=representation' }, body: JSON.stringify(riga) });
    nuovo = true;
  } else if (body.aggiorna === true) {
    const { user_id: _u, ...campi } = riga;
    [cibo] = await rest(`al_foods?id=eq.${cibo.id}&select=*`, {
      method: 'PATCH', headers: { Prefer: 'return=representation' },
      body: JSON.stringify({ ...campi, updated_at: new Date().toISOString() }),
    });
  }

  let diario = null;
  let target: unknown = null;
  const d = body.diario as Record<string, unknown> | undefined;
  if (d) {
    const pasto = String(d.pasto ?? 'fuori_pasto');
    if (!PASTI.includes(pasto)) return ko(`diario.pasto: uno fra ${PASTI.join(', ')}`);
    const giorno = String(d.giorno ?? oggiRoma());
    if (!/^\d{4}-\d{2}-\d{2}$/.test(giorno)) return ko('diario.giorno: AAAA-MM-GG');
    const grammi = num(d.grammi) ?? num(cibo!.default_grams) ?? 100;
    if (!grammi) return ko('diario.grammi non valido');
    const log: Record<string, unknown> = {
      user_id: user, day: giorno, meal: pasto, food_id: cibo!.id, name: cibo!.name, brand: cibo!.brand,
      grams: grammi, unit: cibo!.unit ?? 'g',
    };
    for (const c of NUMERI) log[c] = cibo![c];
    const [r] = await rest('al_log?select=id,day,meal,grams', { method: 'POST', headers: { Prefer: 'return=representation' }, body: JSON.stringify(log) });
    await rest(`al_foods?id=eq.${cibo!.id}`, {
      method: 'PATCH', body: JSON.stringify({ times_used: Number(cibo!.times_used ?? 0) + 1 }),
    });
    diario = { id: r.id, giorno: r.day, pasto: r.meal, grammi: Number(r.grams),
      kcal: Math.round(Number(cibo!.kcal_100g) * Number(r.grams) / 100) };
    // Il target del giorno, come lo fissa l'app alla prima riga. Un errore qui non disfa
    // la riga già scritta: si dice e basta.
    try {
      const t = await rpc('al_congela_giorno_per', { p_user: user, p_giorno: giorno });
      target = t?.ok === false ? { errore: t.error ?? t.motivo ?? 'non fissato' } : Math.round(Number(t?.kcal));
    } catch (e) { target = { errore: String((e as Error)?.message ?? e) }; }
  }

  return json({ ok: true, alimento: { id: cibo!.id, name: cibo!.name, nuovo }, diario, target });
}

async function conto(user: string, g: unknown) {
  const oggi = oggiRoma();
  const giorno = String(g ?? oggi);
  if (!/^\d{4}-\d{2}-\d{2}$/.test(giorno)) return ko('giorno: AAAA-MM-GG');
  // Un giorno che ha già righe e non è fissato (righe scritte prima della v1.1.0, o dal
  // connettore) si fissa qui, come farebbe l'app.
  const gia: unknown[] = await rest(`al_log?select=id&user_id=eq.${user}&day=eq.${giorno}&limit=1`);
  if (gia.length && giorno <= oggi) await rpc('al_congela_giorno_per', { p_user: user, p_giorno: giorno });
  const c = await rpc('al_conto_per', { p_user: user, p_oggi: oggi });
  if (c?.ok === false) return ko(String(c.error ?? 'conto non riuscito'));
  const t = c?.giorni?.[giorno]?.target;
  const righe: Record<string, unknown>[] = await rest(
    `al_log?select=id,meal,name,grams,unit,kcal_100g&user_id=eq.${user}&day=eq.${giorno}&order=created_at`,
  );
  const mangiate = Math.round(righe.reduce((s, r) => s + Number(r.kcal_100g ?? 0) * Number(r.grams) / 100, 0));
  const target = t?.ok ? Math.round(Number(t.kcal)) : null;
  return json({
    ok: true, giorno, target, congelato: t?.congelato ?? null, mangiate,
    restano: target == null ? null : target - mangiate,
    avviso: t?.avviso ?? null, motivo: t?.ok ? null : (t?.motivo ?? 'giorno fuori dal conto'),
    righe: righe.map((r) => ({ id: r.id, pasto: r.meal, nome: r.name, quantita: Number(r.grams), unita: r.unit,
      kcal: Math.round(Number(r.kcal_100g ?? 0) * Number(r.grams) / 100) })),
  });
}

Deno.serve(async (req) => {
  if (req.method === 'OPTIONS') return new Response('ok', { headers: corsHeaders });
  if (req.method !== 'POST') return ko('Solo POST', 405);
  let body: Record<string, unknown>;
  try { body = await req.json(); } catch { return ko('JSON non valido'); }
  const token = String(body.token ?? '').trim();
  if (!token) return ko('Token mancante', 401);
  try {
    const res = await fetch(`${SUPABASE_URL}/rest/v1/rpc/al__utente`, {
      method: 'POST', headers: { ...svc, 'Content-Type': 'application/json' }, body: JSON.stringify({ p_token: token }),
    });
    const user = res.ok ? await res.json() : null;
    if (!user) return ko('Token non valido', 401);
    const azione = String(body.azione ?? 'registra');
    if (azione === 'cerca') return await cerca(String(user), body.testo);
    if (azione === 'registra') return await registra(String(user), body);
    if (azione === 'conto') return await conto(String(user), body.giorno);
    return ko(`Azione sconosciuta: ${azione}`);
  } catch (e) {
    return ko(String((e as Error)?.message ?? e), 500);
  }
});
