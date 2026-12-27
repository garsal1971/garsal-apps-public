-- 💶 Cedole e dividendi incassati (finanza.html v1.53.0).
--
-- `fnz_transactions` conosce solo BUY e SELL, e deve restare così: da lì escono quantità e
-- costo medio, che un provento non tocca. `importo` è il NETTO accreditato sul conto, in euro
-- interi (non in quota: la quota la applica la pagina col possesso % del portafoglio).
--
-- `sal_transaction_id` è il movimento di Spese Personali da cui viene la riga. Un accredito
-- cumulativo («titolo A, titolo B») genera più righe, una per titolo: per questo l'unicità è
-- su movimento + prodotto. `stimato` = importo ripartito a stima fra i titoli dell'accredito.
CREATE TABLE IF NOT EXISTS fnz_proventi (
  id                 uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  user_id            uuid NOT NULL REFERENCES auth.users(id) ON DELETE CASCADE,
  portfolio_id       uuid NOT NULL REFERENCES fnz_portfolios(id) ON DELETE CASCADE,
  product_id         uuid NOT NULL REFERENCES fnz_products(id) ON DELETE RESTRICT,
  tipo               text NOT NULL CHECK (tipo IN ('cedola', 'dividendo')),
  data               date NOT NULL,
  importo            numeric NOT NULL CHECK (importo > 0),
  stimato            boolean NOT NULL DEFAULT false,
  sal_transaction_id uuid REFERENCES sal_transactions(id) ON DELETE SET NULL,
  note               text,
  created_at         timestamptz NOT NULL DEFAULT now(),
  UNIQUE (sal_transaction_id, product_id)
);

CREATE INDEX IF NOT EXISTS fnz_proventi_portafoglio ON fnz_proventi (portfolio_id, data);

ALTER TABLE fnz_proventi ENABLE ROW LEVEL SECURITY;

DROP POLICY IF EXISTS fnz_proventi_own ON fnz_proventi;
CREATE POLICY fnz_proventi_own ON fnz_proventi FOR ALL
  USING (auth.uid() = user_id) WITH CHECK (auth.uid() = user_id);

COMMENT ON TABLE fnz_proventi IS
  'Cedole e dividendi netti incassati, dagli accrediti del conto. Sommati al guadagno totale in finanza.html (KPI), non nel grafico Andamento.';
