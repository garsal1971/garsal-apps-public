import { serve } from "https://deno.land/std@0.177.0/http/server.ts";
import { createClient } from "npm:@supabase/supabase-js@2";

const VERSION = "1.8.1";
// Scoperto concesso sul Conto Spese Personali, tolto dal saldo letto dalla banca.
const SCOPERTO_CONTO = 10000;
const CORS = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers": "authorization, x-client-info, apikey, content-type",
  "Access-Control-Allow-Methods": "POST, OPTIONS",
};

// Attesa massima per l'aggiornamento prezzi preliminare. get-prices fa scraping
// su più fonti e può durare minuti: se sfora si prosegue comunque con i prezzi
// già in fnz_price_history, meglio uno snapshot con prezzi vecchi che nessuno.
const PRICES_TIMEOUT_MS = 5 * 60 * 1000;

type Row = Record<string, any>;

function log(level: string, message: string, data?: unknown) {
  console.log(JSON.stringify({ timestamp: new Date().toISOString(), level, message, ...(data === undefined ? {} : { data }) }));
}

function json(body: unknown, status = 200) {
  return new Response(JSON.stringify(body), { status, headers: { ...CORS, "Content-Type": "application/json" } });
}

function num(value: unknown): number {
  const n = typeof value === "number" ? value : parseFloat(String(value));
  return Number.isFinite(n) ? n : 0;
}

// Data di oggi in Europa/Roma. Il job gira alle 23:00 locali: usare la data UTC
// darebbe il giorno giusto lo stesso, ma solo per coincidenza del fuso — meglio
// essere espliciti, così resta corretto anche se l'orario del cron cambia.
function romeToday(): string {
  return new Intl.DateTimeFormat("en-CA", {
    timeZone: "Europe/Rome", year: "numeric", month: "2-digit", day: "2-digit",
  }).format(new Date());
}

// Il giorno del saldo: quello della banca o, se la banca non lo dà (`data` null), il giorno di
// Roma in cui è stato letto. Gemella di `dataSaldo` in finanza.html.
function dataSaldo(v: Row): string | null {
  if (v.data) return String(v.data).slice(0, 10);
  const d = new Date(v.letto_il ?? NaN);
  return isNaN(d.getTime()) ? null : new Intl.DateTimeFormat("en-CA", {
    timeZone: "Europe/Rome", year: "numeric", month: "2-digit", day: "2-digit",
  }).format(d);
}

// ── Logica di calcolo ──────────────────────────────────────────────────────
// Dalla v1.2.0 questa è l'UNICA implementazione dello snapshot: finanza.html non
// ne costruisce più uno suo, lo chiede qui col JWT dell'utente (vedi chiChiama).
// ⚠️ La pagina tiene però una gemella di portfolioStats / computeLoanValue /
// computePricesFromHistory per la dashboard dal vivo: se una di quelle cambia là,
// va cambiata anche qui, o lo snapshot direbbe un numero diverso da quello a schermo.
//
// ⚠️ Posizioni (quantità e costo medio) e liquidità NON sono più qui: le danno
// le RPC `fnz_posizioni` / `fnz_liquidita` (v1.1.0,
// `20260924140000_fnz_posizioni_liquidita.sql`), le stesse che legge
// finanza.html. Qui resta il valore: quantità × prezzo.

// Ultimo prezzo noto per simbolo, dedotto da fnz_price_history.
function pricesFromHistory(priceHistory: Row[]): Record<string, number> {
  const grouped: Record<string, Row[]> = {};
  for (const h of priceHistory) (grouped[h.symbol] ||= []).push(h);

  const prices: Record<string, number> = {};
  for (const [symbol, entries] of Object.entries(grouped)) {
    entries.sort((a, b) => String(a.id).localeCompare(String(b.id)));
    entries.sort((a, b) => String(a.price_date).localeCompare(String(b.price_date)));
    const last = entries[entries.length - 1];
    if (last) prices[symbol] = num(last.price);
  }
  return prices;
}

type Holding = {
  product: Row; qty: number; avgCost: number | null; costBasis: number;
  currentPrice: number | null; currentValue: number | null;
  pnl: number | null; pnlPct: number | null; senzaCosto: boolean;
};

// Le posizioni di un portafoglio, dalle righe di `fnz_posizioni` (già nell'ordine
// della prima transazione), valorizzate coi prezzi.
function computeHoldings(
  positions: Row[], products: Map<string, Row>, prices: Record<string, number>, portfolioId: string,
): Holding[] {
  const out: Holding[] = [];
  for (const r of positions) {
    if (r.scope !== "portfolio" || r.scope_id !== portfolioId) continue;
    const product = products.get(r.product_id);
    if (!product) continue;
    const qty = num(r.qty);
    const currentPrice = product.symbol in prices ? prices[product.symbol] : null;
    const currentValue = currentPrice != null ? qty * currentPrice : null;
    // ⚠️ Portafoglio a saldi (il CRYPTO, `fnz_portfolios.gestione = 'saldi'`): costo NULL.
    // Niente P&L — non costo zero, che farebbe tutto il valore guadagno — e senza prezzo
    // vale 0. Gemella di computeHoldings in finanza.html: cambiarle insieme.
    if (r.cost_basis == null) {
      out.push({ product, qty, avgCost: null, costBasis: 0, currentPrice,
                 currentValue: currentValue ?? 0, pnl: null, pnlPct: null, senzaCosto: true });
      continue;
    }
    const costBasis = num(r.cost_basis);
    const avgCost = qty > 0 ? costBasis / qty : 0;
    const pnl = currentValue != null ? currentValue - costBasis : null;
    const pnlPct = costBasis > 0 && pnl != null ? (pnl / costBasis) * 100 : null;
    out.push({ product, qty, avgCost, costBasis, currentPrice, currentValue, pnl, pnlPct, senzaCosto: false });
  }
  return out;
}

type PortfolioStat = {
  portfolio: Row; holdings: Holding[]; totalValue: number; cash: number;
  totalCost: number; pnl: number; pnlPct: number;
};

function portfolioStats(
  portfolios: Row[], positions: Row[], products: Map<string, Row>, prices: Record<string, number>,
  cashOf: Map<string, number>, versatoSaldi: Map<string, number> = new Map(),
): PortfolioStat[] {
  return portfolios.map((p) => {
    const own = (num(p.ownership_percentage) || 100) / 100;
    const holdings = computeHoldings(positions, products, prices, p.id);
    const titoli = holdings.reduce((s, x) => s + (x.currentValue ?? x.costBasis), 0) * own;
    const cash = (cashOf.get(p.id) ?? 0) * own;
    const totalCost = holdings.reduce((s, x) => s + x.costBasis, 0) * own;
    // P&L sui soli titoli: la liquidità non guadagna né perde, e sommarla al valore senza
    // sommarla al costo la farebbe comparire come utile il giorno che entra sul conto.
    // …e sui soli titoli CON un costo: le monete di un portafoglio a saldi non ne hanno.
    const senzaCosto = holdings.filter((x) => x.senzaCosto).reduce((s, x) => s + (x.currentValue ?? 0), 0) * own;
    let pnl = titoli - senzaCosto - totalCost;
    // ⚠️ Portafoglio a saldi col fondo collegato: l'investito è il VERSATO nel fondo
    // (nominale, quel che fa quota), e il P&L è tutto il valore meno quello. Gemella di
    // portfolioStats in finanza.html: cambiarle insieme.
    let cost = totalCost;
    const versato = versatoSaldi.get(p.id);
    if (versato != null) { cost = totalCost + versato * own; pnl = titoli - cost; }
    return {
      portfolio: p, holdings, totalValue: titoli + cash, cash, totalCost: cost, pnl,
      pnlPct: cost > 0 ? (pnl / cost) * 100 : 0,
    };
  });
}

// Debito residuo di un mutuo o prestito, quota di competenza inclusa.
function computeLoanValue(loan: Row, loanRepayments: Row[]): number {
  const today = new Date();
  const own = (num(loan.ownership_percentage) || 100) / 100;

  // PERSONALE si calcola come un MUTUO (piano di ammortamento): gemella di aRate() in finanza.html.
  if (loan.type === "MUTUO" || loan.type === "PERSONALE") {
    const capitale = num(loan.capitale);
    const rata = num(loan.rata);
    const totaleRate = parseInt(String(loan.totale_rate), 10);
    const start = new Date(loan.giorno_prima_rata);

    let mesiPagati = (today.getFullYear() - start.getFullYear()) * 12 + (today.getMonth() - start.getMonth());
    mesiPagati = Math.max(0, Math.min(mesiPagati, totaleRate));

    // Tasso implicito della rata: Newton-Raphson sul valore attuale dell'annualità.
    let rate = 0.01;
    const tol = 1e-7;
    for (let i = 0; i < 1000; i++) {
      const f = rata * (1 - Math.pow(1 + rate, -totaleRate)) / rate - capitale;
      const df = (-rata * (1 - Math.pow(1 + rate, -totaleRate)) / (rate * rate)) +
                 (rata * totaleRate * Math.pow(1 + rate, -totaleRate - 1) / rate);
      const newRate = rate - f / df;
      if (Math.abs(newRate - rate) < tol) { rate = newRate; break; }
      rate = newRate;
    }

    if (Math.abs(rate) < 1e-8) return (capitale - rata * mesiPagati) * own;
    return (capitale * Math.pow(1 + rate, mesiPagati) - rata * (Math.pow(1 + rate, mesiPagati) - 1) / rate) * own;
  }

  // PRESTITO: capitale che matura interesse composto, ridotto dai rimborsi.
  const C = num(loan.capitale);
  const i = num(loan.interesse) / 100;
  const todayStr = today.toISOString().slice(0, 10);
  const repayments = loanRepayments
    .filter((r) => r.loan_id === loan.id && r.date <= todayStr)
    .slice()
    .sort((a, b) => String(a.date).localeCompare(String(b.date)) || String(a.created_at).localeCompare(String(b.created_at)));

  let balance = C;
  let cursorStr = loan.data_inizio_prestito;
  for (const r of repayments) {
    const days = Math.max(0, (+new Date(r.date) - +new Date(cursorStr)) / 86400000);
    balance = balance * Math.pow(1 + i, days / 365.25) - num(r.amount);
    cursorStr = r.date;
  }
  const daysToToday = Math.max(0, (+new Date(todayStr) - +new Date(cursorStr)) / 86400000);
  return balance * Math.pow(1 + i, daysToToday / 365.25) * own;
}

// Credito residuo (capitale ancora da restituire) di un credito personale, in quota.
// ⚠️ Gemella di pianoCredito / computeCreditValue in finanza.html: cambiarle insieme.
function computeCreditValue(c: Row, oggi: string): number {
  const cent = (x: number) => Math.round(x * 100) / 100;
  const n = parseInt(String(c.totale_rate), 10), i = num(c.interesse) / 100 / 12;
  const own = (num(c.ownership_percentage) || 100) / 100;
  let residuo = num(c.capitale);
  const rata = cent(i > 0 ? residuo * i / (1 - Math.pow(1 + i, -n)) : residuo / n);
  const [y, m, d] = String(c.giorno_prima_rata).split("-").map(Number);
  for (let k = 0; k < n; k++) {
    const ultimo = new Date(Date.UTC(y, m + k, 0)).getUTCDate();
    const data = new Date(Date.UTC(y, m - 1 + k, Math.min(d, ultimo))).toISOString().slice(0, 10);
    if (data > oggi) break;
    const capitale = k === n - 1 ? residuo : Math.min(residuo, cent(rata - cent(residuo * i)));
    residuo = cent(residuo - capitale);
  }
  return residuo * own;
}

type ContoPersonale = { saldo: number; data: string | null };

type SnapshotPayload = {
  topLevel: { patrimonio_netto: number; portafogli_totali: number; asset_totali: number; debiti_totali: number };
  // `conto_personale`: il saldo sommato ad asset e patrimonio. `null` = non letto (e quindi non
  // sommato); chiave assente = il conto è di un altro utente, o snapshot prima della v1.8.0.
  details: {
    portfolios: Row[]; loans: Row[]; credits: Row[]; other_assets: Row[];
    conto_personale?: ContoPersonale | null;
  };
};

function buildSnapshotPayload(
  portfolios: Row[], positions: Row[], products: Map<string, Row>, prices: Record<string, number>,
  loans: Row[], loanRepayments: Row[], otherAssets: Row[], cashOf: Map<string, number>,
  versatoSaldi: Map<string, number> = new Map(),
  conto: ContoPersonale | null | undefined = undefined,
  credits: Row[] = [],
  oggi = romeToday(),
): SnapshotPayload {
  const contoSal = conto?.saldo ?? 0;
  const stats = portfolioStats(portfolios, positions, products, prices, cashOf, versatoSaldi);
  const grandValue = stats.reduce((s, x) => s + x.totalValue, 0);
  const totalLoans = loans.reduce((s, l) => s + (computeLoanValue(l, loanRepayments) || 0), 0);
  // danaro_rosa è escluso dai totali del patrimonio (come in finanza.html)
  const visibleAssets = otherAssets.filter((a) => a.asset_type !== "danaro_rosa");
  const totalOther = visibleAssets.reduce((s, a) => s + num(a.value) * (num(a.ownership_percentage) || 100) / 100, 0);

  // Crediti personali: soldi che mi devono, quindi asset.
  const creditDetails = credits.map((c) => ({
    id: c.id, name: c.name, ownership_pct: num(c.ownership_percentage) || 100,
    residual_value: computeCreditValue(c, oggi),
  }));
  const totalCredits = creditDetails.reduce((s, c) => s + c.residual_value, 0);

  const portfolioDetails = stats.map(({ portfolio: p, holdings, totalValue, cash, totalCost, pnl, pnlPct }) => {
    const own = (num(p.ownership_percentage) || 100) / 100;
    return {
      id: p.id, name: p.name, color: p.color,
      ownership_pct: num(p.ownership_percentage) || 100,
      total_value: totalValue,
      total_value_full: own > 0 ? totalValue / own : totalValue,
      // Quanto del valore è liquidità non investita: senza, uno snapshot storico non lascia
      // capire perché il portafoglio valeva quella cifra pur avendo pochi titoli.
      cash,
      total_cost: totalCost, pnl, pnl_pct: pnlPct,
      holdings: holdings.map((hh) => ({
        symbol: hh.product.symbol, name: hh.product.name, asset_type: hh.product.asset_type,
        qty: hh.qty, avg_cost: hh.avgCost, cost_basis: hh.costBasis,
        current_price: hh.currentPrice, current_value: hh.currentValue,
        current_value_quota: hh.currentValue != null ? hh.currentValue * own : null,
        pnl: hh.pnl, pnl_pct: hh.pnlPct,
      })),
    };
  });

  const loanDetails = loans.map((l) => {
    const value = computeLoanValue(l, loanRepayments);
    const own = (num(l.ownership_percentage) || 100) / 100;
    return {
      id: l.id, type: l.type, name: l.name || ({ MUTUO: "Mutuo", PERSONALE: "Prestito personale" } as Record<string, string>)[l.type] || "Altro prestito",
      ownership_pct: num(l.ownership_percentage) || 100,
      residual_value: value,
      residual_value_full: own > 0 ? value / own : value,
    };
  });

  const assetDetails = visibleAssets.map((a) => {
    const own = (num(a.ownership_percentage) || 100) / 100;
    return {
      id: a.id, title: a.title, asset_type: a.asset_type,
      value: num(a.value),
      ownership_pct: num(a.ownership_percentage) || 100,
      ownership_value: num(a.value) * own,
      valuation_date: a.valuation_date,
    };
  });

  return {
    topLevel: {
      // Il saldo del Conto Spese Personali (cm_settings `sal_saldo`) è liquidità: entra negli
      // asset e nel patrimonio, non nei portafogli — come la voce Liquidità della Dashboard.
      patrimonio_netto: grandValue + totalOther + contoSal + totalCredits - totalLoans,
      portafogli_totali: grandValue,
      asset_totali: grandValue + totalOther + contoSal + totalCredits,
      debiti_totali: totalLoans,
    },
    details: {
      portfolios: portfolioDetails, loans: loanDetails, credits: creditDetails, other_assets: assetDetails,
      ...(conto === undefined ? {} : { conto_personale: conto }),
    },
  };
}

// ── Chi chiama ─────────────────────────────────────────────────────────────
// ⚠️ Fino alla v1.1.0 qui non si controllava niente: con la sola chiave pubblica
// chiunque poteva far girare lo snapshot di tutti gli utenti (e l'aggiornamento
// prezzi, che fa scraping per minuti). Ora passano due chiamanti e basta:
//   • il SERVICE ROLE (il job pg_cron delle 23:00) — tutti gli utenti;
//   • un UTENTE col suo JWT (finanza.html all'apertura e dal 💾) — il suo solo
//     snapshot, e senza aggiornare i prezzi.
// La firma la verifica la piattaforma (verify_jwt resta acceso su questa funzione,
// come su notification-action): qui arriva solo un JWT buono, e se ne legge il ruolo.
// La chiave anon è un JWT buono col ruolo `anon`, ed è lei che resta fuori.
function chiChiama(req: Request): { serviceRole: boolean; userId: string | null } {
  const token = (req.headers.get("Authorization") ?? "").replace(/^Bearer\s+/i, "");
  // La stessa chiave che la funzione ha nei suoi segreti: il riconoscimento più diretto.
  const chiave = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY");
  if (chiave && token === chiave) return { serviceRole: true, userId: null };
  try {
    const b64 = token.split(".")[1].replace(/-/g, "+").replace(/_/g, "/");
    const payload = JSON.parse(atob(b64 + "=".repeat((4 - (b64.length % 4)) % 4)));
    return {
      serviceRole: payload.role === "service_role",
      userId: payload.role === "authenticated" && typeof payload.sub === "string" ? payload.sub : null,
    };
  } catch {
    return { serviceRole: false, userId: null };
  }
}

// ── Handler ────────────────────────────────────────────────────────────────

serve(async (req) => {
  const startTime = Date.now();
  if (req.method === "OPTIONS") return new Response("ok", { headers: CORS });
  if (req.method !== "POST") return json({ error: "Method not allowed" }, 405);

  const chi = chiChiama(req);
  if (!chi.serviceRole && !chi.userId) {
    return json({ error: { message: "Serve un login valido" } }, 401);
  }
  // Un utente scrive il suo solo snapshot, e i prezzi non li aggiorna: quello è il
  // lavoro del job notturno, e da un'apertura di pagina durerebbe minuti.
  const soloUtente = chi.serviceRole ? null : chi.userId;

  let body: Row = {};
  try { body = await req.json(); } catch { /* corpo vuoto: va bene */ }
  if (soloUtente) body.skipPrices = true;

  const supabaseUrl = Deno.env.get("SUPABASE_URL");
  const serviceRoleKey = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY");
  if (!supabaseUrl || !serviceRoleKey) {
    return json({ error: "Server configuration error: missing Supabase env vars" }, 500);
  }
  const supabase = createClient(supabaseUrl, serviceRoleKey);

  // ── 1. Aggiornamento prezzi preliminare ─────────────────────────────────
  let pricesResult: unknown = "skipped";
  if (body.skipPrices !== true) {
    try {
      const controller = new AbortController();
      const timer = setTimeout(() => controller.abort(), PRICES_TIMEOUT_MS);
      const res = await fetch(`${supabaseUrl}/functions/v1/get-prices`, {
        method: "POST",
        headers: { "Content-Type": "application/json", "Authorization": `Bearer ${serviceRoleKey}` },
        body: "{}",
        signal: controller.signal,
      });
      clearTimeout(timer);
      pricesResult = res.ok ? await res.json() : `HTTP ${res.status}`;
      log("INFO", "get-prices completato", { pricesResult });
    } catch (err) {
      // Timeout o errore di rete: si prosegue con i prezzi già in archivio.
      pricesResult = `error: ${err instanceof Error ? err.message : String(err)}`;
      log("WARN", "get-prices non completato, snapshot con i prezzi esistenti", { pricesResult });
    }
  }

  // Legge una tabella per intero, a pagine. PostgREST tronca le risposte oltre
  // un certo numero di righe: senza paginazione una tabella cresciuta abbastanza
  // (transazioni, storico prezzi) arriverebbe monca e lo snapshot risulterebbe
  // sbagliato senza che nulla segnali l'errore.
  const PAGE = 1000;
  const fetchAll = async (table: string, columns: string, orderBy: string): Promise<Row[]> => {
    const out: Row[] = [];
    for (let from = 0; ; from += PAGE) {
      const { data, error } = await supabase
        .from(table).select(columns).order(orderBy, { ascending: true }).range(from, from + PAGE - 1);
      if (error) throw new Error(`${table}: ${error.message}`);
      const page = (data ?? []) as Row[];
      out.push(...page);
      if (page.length < PAGE) return out;
    }
  };

  // ── 2. Caricamento dati (service role: vede tutti gli utenti) ───────────
  try {
    const [portfolios, products, priceHistory, loans, loanRepayments, otherAssets, credits] = await Promise.all([
      fetchAll("fnz_portfolios", "id,user_id,name,color,ownership_percentage,gestione", "id"),
      fetchAll("fnz_products", "id,symbol,name,asset_type", "id"),
      fetchAll("fnz_price_history", "id,symbol,price,price_date", "id"),
      fetchAll("fnz_loans", "*", "id"),
      fetchAll("fnz_loan_repayments", "loan_id,date,amount,created_at", "id"),
      fetchAll("fnz_other_assets", "id,user_id,title,asset_type,value,valuation_date,ownership_percentage", "id"),
      fetchAll("fnz_credits", "*", "id"),
    ]);
    log("INFO", "Dati caricati", {
      portfolios: portfolios.length, products: products.length,
      priceHistory: priceHistory.length, loans: loans.length, otherAssets: otherAssets.length, credits: credits.length,
    });

    const productMap = new Map<string, Row>(products.map((p: Row) => [p.id, p]));

    // Saldo del Conto Spese Personali: lo scrive spese-personali.html in cm_settings, che non
    // ha user_id. Va al solo proprietario del conto da cui è stato letto (`conto`), mai a tutti.
    let conto: ContoPersonale | null = null, contoSalUser: string | null = null;
    try {
      const { data: st } = await supabase.from("cm_settings").select("value").eq("key", "sal_saldo").maybeSingle();
      let v: Row | null = null;
      try { v = st?.value ? JSON.parse(st.value) : null; } catch { v = null; }
      if (v && Number.isFinite(Number(v.importo)) && v.conto) {
        const { data: bc } = await supabase.from("cm_bank_connections").select("user_id").eq("id", v.conto).maybeSingle();
        // Al netto dello scoperto concesso (SCOPERTO_CONTO, lo stesso di finanza.html e
        // spese-personali.html): il saldo della banca lo comprende.
        if (bc?.user_id) {
          conto = { saldo: Number(v.importo) - SCOPERTO_CONTO, data: dataSaldo(v) };
          contoSalUser = bc.user_id;
        }
      }
    } catch (e) {
      log("WARN", "Saldo Spese Personali non letto", { message: (e as Error).message });
    }
    const prices = pricesFromHistory(priceHistory);

    // ── 3. Uno snapshot per ogni utente che ha dati di Finanza ─────────────
    const userIds = new Set<string>();
    for (const p of portfolios) userIds.add(p.user_id);
    for (const l of loans) userIds.add(l.user_id);
    for (const a of otherAssets) userIds.add(a.user_id);
    for (const c of credits) userIds.add(c.user_id);
    if (soloUtente) {
      const presente = userIds.has(soloUtente);
      userIds.clear();
      if (presente) userIds.add(soloUtente);
    }

    const snapshotDate = romeToday();
    const written: Row[] = [];

    for (const userId of userIds) {
      const userPortfolios = portfolios.filter((p: Row) => p.user_id === userId);
      // Posizioni e liquidità dal database, ristrette all'utente: il service role non ha
      // RLS, ed è `p_user` a fare da filtro. ⚠️ Se non rispondono lo snapshot di quell'utente
      // NON si scrive: coi portafogli a zero sarebbe una fotografia falsa in archivio.
      const [posRes, liqRes] = await Promise.all([
        supabase.rpc("fnz_posizioni", { p_user: userId }),
        supabase.rpc("fnz_liquidita", { p_user: userId }),
      ]);
      if (posRes.error || liqRes.error) {
        const message = (posRes.error || liqRes.error)!.message;
        log("ERROR", "Posizioni non lette, snapshot saltato", { userId, message });
        written.push({ user_id: userId, ok: false, error: `posizioni: ${message}` });
        continue;
      }
      const userPositions = (posRes.data ?? []) as Row[];
      const cashOf = new Map<string, number>(
        ((liqRes.data ?? []) as Row[]).map((r) => [r.portfolio_id, num(r.cash)]),
      );
      const saldiIds = new Set(userPortfolios.filter((p: Row) => p.gestione === "saldi").map((p: Row) => p.id));
      const versatoSaldi = new Map<string, number>(
        ((liqRes.data ?? []) as Row[])
          .filter((r) => saldiIds.has(r.portfolio_id) && r.versato != null)
          .map((r) => [r.portfolio_id, num(r.versato)]),
      );
      const userLoans = loans.filter((l: Row) => l.user_id === userId);
      const loanIds = new Set(userLoans.map((l: Row) => l.id));
      const userRepayments = loanRepayments.filter((r: Row) => loanIds.has(r.loan_id));
      const userAssets = otherAssets.filter((a: Row) => a.user_id === userId);

      const { topLevel, details } = buildSnapshotPayload(
        userPortfolios, userPositions, productMap, prices, userLoans, userRepayments, userAssets,
        cashOf, versatoSaldi, contoSalUser && userId !== contoSalUser ? undefined : conto,
        credits.filter((c: Row) => c.user_id === userId), snapshotDate,
      );

      const { error } = await supabase.from("fnz_dashboard_snapshots").upsert({
        user_id: userId,
        snapshot_date: snapshotDate,
        patrimonio_netto: topLevel.patrimonio_netto,
        portafogli_totali: topLevel.portafogli_totali,
        asset_totali: topLevel.asset_totali,
        debiti_totali: topLevel.debiti_totali,
        details,
        updated_at: new Date().toISOString(),
      }, { onConflict: "user_id,snapshot_date" });

      if (error) {
        log("ERROR", "Upsert snapshot fallito", { userId, message: error.message });
        written.push({ user_id: userId, ok: false, error: error.message });
        continue;
      }
      log("INFO", "Snapshot salvato", { userId, snapshotDate, ...topLevel });
      written.push({ user_id: userId, ok: true, ...topLevel });
    }

    return json({
      message: "OK", version: VERSION, snapshot_date: snapshotDate,
      users: written.length, written, prices: pricesResult,
      totalTimeMs: Date.now() - startTime,
    });
  } catch (err) {
    const msg = err instanceof Error ? err.message : String(err);
    log("ERROR", "save-snapshot fallita", { error: msg });
    return json({ error: msg }, 500);
  }
});
