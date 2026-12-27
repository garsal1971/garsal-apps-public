-- 🏦 I movimenti su titoli del Conto Personale diventano operazioni di Finanza (sal-sync v1.4.0).
--
-- fnz_titoli_banca: il codice titolo che UniCredit scrive nella causale (sei o sette cifre) → il
-- prodotto e il portafoglio di Finanza. product_id NULL = codice visto e non ancora abbinato:
-- lo si abbina una volta sola da finanza.html → 📥 Da confermare. Le righe si scrivono dall'app,
-- mai da una migration: dicono quali titoli si possiedono.
CREATE TABLE IF NOT EXISTS fnz_titoli_banca (
  user_id      uuid NOT NULL REFERENCES auth.users(id) ON DELETE CASCADE,
  codice       text NOT NULL,
  nome         text,
  product_id   uuid REFERENCES fnz_products(id) ON DELETE SET NULL,
  portfolio_id uuid REFERENCES fnz_portfolios(id) ON DELETE SET NULL,
  dossier_id   uuid REFERENCES fnz_dossiers(id) ON DELETE SET NULL,
  created_at   timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (user_id, codice)
);

ALTER TABLE fnz_titoli_banca ENABLE ROW LEVEL SECURITY;
DROP POLICY IF EXISTS fnz_titoli_banca_own ON fnz_titoli_banca;
CREATE POLICY fnz_titoli_banca_own ON fnz_titoli_banca FOR ALL
  USING (auth.uid() = user_id) WITH CHECK (auth.uid() = user_id);

-- Il conto dà l'importo e non le quote: quantità e prezzo restano NULL finché non si conferma.
ALTER TABLE fnz_pending_transactions ALTER COLUMN quantity DROP NOT NULL;
ALTER TABLE fnz_pending_transactions ALTER COLUMN price DROP NOT NULL;
ALTER TABLE fnz_pending_transactions
  ADD COLUMN IF NOT EXISTS codice_banca text,
  ADD COLUMN IF NOT EXISTS sal_transaction_ids uuid[],
  ADD COLUMN IF NOT EXISTS allinea_transaction_id uuid REFERENCES fnz_transactions(id) ON DELETE SET NULL;

COMMENT ON COLUMN fnz_pending_transactions.sal_transaction_ids IS
  'I movimenti di sal_transactions da cui viene la riga (un ordine può avere più eseguiti).';
COMMENT ON COLUMN fnz_pending_transactions.allinea_transaction_id IS
  'Operazione già in Finanza che somiglia ma ha un altro importo: confermando si allinea a quello della banca.';
