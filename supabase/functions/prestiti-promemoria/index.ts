// ============================================================
// prestiti-promemoria v1.0.0 — gli avvisi a Rosa sui suoi prestiti (fnz_credits)
//
// Chi la chiama: il job pg_cron 'prestiti-promemoria', ogni mattina, e sal-sync appena registra
// una rata. Solo service role.
//
//   📅 3 giorni prima della scadenza · ✅ rata ricevuta, quanto resta · ⚠️ in ritardo da più di
//   7 giorni, una volta sola. Quali mandare lo dice avvisiCrediti (_shared/crediti.ts); un avviso
//   per tipo, con dentro tutti i prestiti.
//
// A chi: gli account di cm_guest_access per situazione-rosa.html che hanno un telefono registrato
// (canale 'android', l'app «Situazione Rosa»). Mai a Salvatore. Senza telefoni non si segna niente
// come mandato.
// ⚠️ I crediti sono quelli con la PAROLA «rosa» nel nome, come fnz_crediti_rosa().
// ⚠️ Prima di un avviso di ritardo si rilegge il conto (sal-sync, silenzioso): le letture
// automatiche sono il 5 e il 28. Se la lettura fallisce, o c'è un bonifico PROVVISORIO che
// somiglia alla rata, l'avviso non parte e si riprova domani.
// ⚠️ fnz_credit_avvisi si scrive prima di mandare; se nessun telefono è stato raggiunto la riga si
// toglie e si riprova al giro dopo.
// ============================================================

import { createClient } from 'npm:@supabase/supabase-js@2';
import { abbinaRate, avvisiCrediti, type Avviso } from '../_shared/crediti.ts';

const VERSION = '1.0.0';
const URL_SB = Deno.env.get('SUPABASE_URL')!;
const SERVICE = Deno.env.get('SUPABASE_SERVICE_ROLE_KEY')!;
const PAGINA = 'situazione-rosa.html';
const ENTITA = '5a100000-0000-4000-8000-000000000011';   // ⚠️ anche in TTL_ENTITA di send-notifications
const sb = createClient(URL_SB, SERVICE);

/** Il ruolo del JWT: la firma l'ha già verificata la piattaforma (verify_jwt). */
function ruolo(req: Request): string | null {
  try {
    const t = (req.headers.get('Authorization') || '').replace(/^Bearer\s+/i, '');
    return JSON.parse(atob(t.split('.')[1].replace(/-/g, '+').replace(/_/g, '/'))).role ?? null;
  } catch { return null; }
}
const chiama = (fn: string, corpo: unknown) => fetch(`${URL_SB}/functions/v1/${fn}`, {
  method: 'POST', headers: { Authorization: `Bearer ${SERVICE}`, 'Content-Type': 'application/json' }, body: JSON.stringify(corpo),
});
async function leggi(q: PromiseLike<{ data: any; error: any }>): Promise<any[]> {
  const { data, error } = await q;
  if (error) throw error;
  return data || [];
}
const eur = (n: number) => n.toLocaleString('it-IT', { style: 'currency', currency: 'EUR' });
const gg = (d: string) => new Date(`${d}T12:00:00Z`).toLocaleDateString('it-IT', { day: 'numeric', month: 'long', timeZone: 'UTC' });

function testo(tipo: Avviso['tipo'], av: Avviso[]): { title: string; body: string } {
  const una = av.length === 1;
  if (tipo === 'scadenza') return {
    title: una ? '📅 Rata in scadenza' : '📅 Rate in scadenza',
    body: av.map((a) => `Il ${gg(a.data)} scade la rata di ${eur(a.importo)}${una ? '' : ` (${a.name})`}`).join('\n'),
  };
  if (tipo === 'ritardo') return {
    title: una ? '⚠️ Rata non ancora ricevuta' : '⚠️ Rate non ancora ricevute',
    body: av.map((a) => `La rata di ${eur(a.importo)} del ${gg(a.data)}${una ? '' : ` (${a.name})`} non risulta ancora pagata`).join('\n'),
  };
  // Più rate dello stesso prestito: il residuo si dice una volta sola.
  const perCredito = new Map<string, Avviso[]>();
  for (const a of av) perCredito.set(a.credit_id, [...(perCredito.get(a.credit_id) || []), a]);
  return {
    title: una ? '✅ Rata ricevuta' : '✅ Rate ricevute',
    body: [...perCredito.values()].map((g) => {
      const cosa = g.length === 1 ? `Ricevuta la rata di ${eur(g[0].importo)}` : `Ricevute ${g.length} rate, ${eur(g.reduce((s, a) => s + a.importo, 0))}`;
      return `${cosa}${perCredito.size > 1 ? ` (${g[0].name})` : ''}: ${g[0].residuo > 0 ? `restano ${eur(g[0].residuo)}` : 'prestito estinto 🎉'}`;
    }).join('\n'),
  };
}

async function manda(tipo: Avviso['tipo'], av: Avviso[], utenti: string[], oggi: string) {
  // Si prenota: chi arriva secondo trova le righe e non manda niente.
  const presi = await leggi(sb.from('fnz_credit_avvisi')
    .upsert(av.map((a) => ({ credit_id: a.credit_id, rata: a.rata, tipo })), { onConflict: 'credit_id,rata,tipo', ignoreDuplicates: true })
    .select('credit_id,rata'));
  const miei = av.filter((a) => presi.some((p) => p.credit_id === a.credit_id && p.rata === a.rata));
  if (!miei.length) return { tipo, saltato: 'già mandato' };
  const libera = async () => {
    for (const a of miei) await sb.from('fnz_credit_avvisi').delete().match({ credit_id: a.credit_id, rata: a.rata, tipo });
  };
  try {
    const t = testo(tipo, miei), righe = [];
    for (const user_id of utenti) {
      const { data: regola, error } = await sb.from('cm_notification_rules').upsert({
        user_id, app: 'spese', entity_id: ENTITA, entity_type: 'task', channel: 'android',
        entity_title: 'Prestiti', enabled: false, reminder_presets: { kind: 'prestiti' }, notification_spec: {},
      }, { onConflict: 'user_id,app,entity_id,channel' }).select('id').single();
      if (error) throw error;
      righe.push({
        rule_id: regola.id, user_id, app: 'spese', entity_id: ENTITA, ...t, channel: 'android',
        fire_at: new Date().toISOString(), status: 'pending', occurrence_id: `${regola.id}:${oggi}:${tipo}`,
        metadata: { telegram_cancel_button: false },
      });
    }
    const coda = await leggi(sb.from('cm_notification_queue').insert(righe).select('id'));
    await (await chiama('send-notifications', {})).text();
    const esiti = await leggi(sb.from('cm_notification_queue').select('status').in('id', coda.map((r) => r.id)));
    if (esiti.length && esiti.every((e) => e.status === 'failed')) {
      await libera();
      return { tipo, rate: miei.length, errore: 'nessun telefono raggiunto: si riprova' };
    }
    return { tipo, rate: miei.length, telefoni: righe.length };
  } catch (e) { await libera(); throw e; }
}

Deno.serve(async (req) => {
  const json = (p: unknown, status = 200) => new Response(JSON.stringify(p), { status, headers: { 'Content-Type': 'application/json' } });
  if (ruolo(req) !== 'service_role') return json({ ok: false, error: 'solo il server' }, 403);
  try {
    const oggi = new Date().toLocaleDateString('sv-SE', { timeZone: 'Europe/Rome' });

    const ospiti = new Set((await leggi(sb.from('cm_guest_access').select('email').eq('page', PAGINA))).map((o) => String(o.email).toLowerCase()));
    const { data: tutti, error: eu } = await sb.auth.admin.listUsers({ perPage: 1000 });
    if (eu) throw eu;
    const ids = tutti.users.filter((u) => ospiti.has((u.email || '').toLowerCase())).map((u) => u.id);
    const disp = await leggi(sb.from('cm_push_devices').select('user_id').eq('enabled', true).neq('platform', 'web').in('user_id', ids));
    const utenti = [...new Set(disp.map((d) => String(d.user_id)))];
    if (!utenti.length) return json({ ok: true, version: VERSION, saltato: 'nessun telefono registrato' });

    const { data: proprietario, error: ep } = await sb.rpc('garsal_user_id');
    if (ep) throw ep;
    const crediti = (await leggi(sb.from('fnz_credits').select('*').eq('user_id', proprietario).order('created_at')))
      .filter((c) => /(^|[^\p{L}\p{N}_])rosa($|[^\p{L}\p{N}_])/iu.test(c.name));
    if (!crediti.length) return json({ ok: true, version: VERSION, saltato: 'nessun prestito' });
    const cid = crediti.map((c) => c.id);
    const incassi = () => leggi(sb.from('fnz_credit_payments').select('*').in('credit_id', cid).eq('escluso', false));
    const mandati = await leggi(sb.from('fnz_credit_avvisi').select('credit_id,rata,tipo').in('credit_id', cid));

    let pagati = await incassi();
    let avvisi = avvisiCrediti(crediti, pagati, mandati, oggi), fermo: string | null = null;
    if (avvisi.some((a) => a.tipo === 'ritardo')) {
      const r = await (await chiama('sal-sync', { silenzioso: true })).json().catch(() => null);
      const e = r?.esiti?.find((x: any) => x.user_id === proprietario);
      if (!r?.ok || !e || e.errore || e.rate_errore) fermo = `conto non riletto: ${e?.errore || e?.rate_errore || r?.error?.message || 'nessun esito'}`;
      pagati = await incassi();
      avvisi = avvisiCrediti(crediti, pagati, mandati, oggi);
      const prov = await leggi(sb.from('sal_transactions').select('id,date,amount,description').eq('user_id', proprietario).eq('provvisorio', true).gt('amount', 0));
      const { nuovi } = abbinaRate(crediti, pagati, prov);
      if (!fermo && nuovi.length) fermo = 'c\'è un bonifico provvisorio che somiglia a una rata';
      if (fermo) avvisi = avvisi.filter((a) => a.tipo !== 'ritardo');
    }

    const esiti: unknown[] = [];
    for (const tipo of ['pagamento', 'scadenza', 'ritardo'] as const) {
      const av = avvisi.filter((a) => a.tipo === tipo);
      if (av.length) esiti.push(await manda(tipo, av, utenti, oggi));
    }
    console.log('[prestiti-promemoria]', JSON.stringify({ oggi, fermo, esiti }));
    return json({ ok: true, version: VERSION, esiti, ritardo_fermo: fermo });
  } catch (e) {
    console.error('[prestiti-promemoria] errore', e);
    return json({ ok: false, error: (e as Error).message || String(e) }, 500);
  }
});
