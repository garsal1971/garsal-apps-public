-- 📥 Operazioni da confermare.
--
-- Le scrive l'attività programmata della domenica, che legge le note informative di
-- Directa arrivate per email (il PDF allegato) e ne ricava l'operazione. NON finiscono
-- in fnz_transactions: restano qui finché non le si guarda in finanza.html → 📥 Da
-- confermare, dove ✅ Conferma scrive la transazione vera (creando il prodotto se
-- l'ISIN non è in anagrafica) e 🗑 Scarta la mette da parte.
--
-- `source_ref` è il numero dell'ordine scritto nel PDF: è la chiave che impedisce di
-- proporre due volte la stessa operazione, anche dopo averla scartata — per questo le
-- righe confermate e scartate restano e non si cancellano.
CREATE TABLE IF NOT EXISTS fnz_pending_transactions (
  id              uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  user_id         uuid NOT NULL REFERENCES auth.users(id) ON DELETE CASCADE,
  source          text NOT NULL DEFAULT 'directa',
  source_ref      text NOT NULL,
  gmail_message_id text,
  account         text,
  portfolio_id    uuid REFERENCES fnz_portfolios(id) ON DELETE SET NULL,
  dossier_id      uuid REFERENCES fnz_dossiers(id) ON DELETE SET NULL,
  product_id      uuid REFERENCES fnz_products(id) ON DELETE SET NULL,
  isin            text,
  product_name    text,
  symbol          text,
  asset_type      text,
  type            text NOT NULL CHECK (type IN ('BUY', 'SELL')),
  quantity        numeric NOT NULL CHECK (quantity > 0),
  price           numeric NOT NULL CHECK (price >= 0),
  commission      numeric NOT NULL DEFAULT 0,
  total           numeric,
  date            date NOT NULL,
  market          text,
  notes           text,
  status          text NOT NULL DEFAULT 'pending' CHECK (status IN ('pending', 'confirmed', 'discarded')),
  transaction_id  uuid REFERENCES fnz_transactions(id) ON DELETE SET NULL,
  created_at      timestamptz NOT NULL DEFAULT now(),
  decided_at      timestamptz,
  UNIQUE (user_id, source, source_ref)
);

CREATE INDEX IF NOT EXISTS fnz_pending_transactions_pending
  ON fnz_pending_transactions (user_id) WHERE status = 'pending';

ALTER TABLE fnz_pending_transactions ENABLE ROW LEVEL SECURITY;

DROP POLICY IF EXISTS fnz_pending_transactions_own ON fnz_pending_transactions;
CREATE POLICY fnz_pending_transactions_own ON fnz_pending_transactions FOR ALL
  USING (auth.uid() = user_id) WITH CHECK (auth.uid() = user_id);

COMMENT ON TABLE fnz_pending_transactions IS
  'Operazioni lette dalle note informative Directa (attività programmata della domenica), in attesa di conferma in finanza.html → 📥 Da confermare. source_ref = numero ordine, unico.';
