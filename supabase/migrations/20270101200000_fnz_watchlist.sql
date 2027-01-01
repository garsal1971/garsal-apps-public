-- 👀 Sotto occhio (finanza.html v1.57.0): i titoli da seguire, posseduti o no.
-- Il titolo è una riga di fnz_products, così get-prices ne aggiorna il prezzo come per gli altri.
-- Quali titoli ci stanno si scrive dall'app, mai da una migration.
CREATE TABLE IF NOT EXISTS fnz_watchlist (
  id              uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  user_id         uuid NOT NULL DEFAULT auth.uid() REFERENCES auth.users(id) ON DELETE CASCADE,
  product_id      uuid NOT NULL REFERENCES fnz_products(id) ON DELETE CASCADE,
  aggiunto_il     date NOT NULL DEFAULT CURRENT_DATE,
  prezzo_iniziale numeric CHECK (prezzo_iniziale > 0),
  nota            text,
  created_at      timestamptz NOT NULL DEFAULT now(),
  UNIQUE (user_id, product_id)
);

ALTER TABLE fnz_watchlist ENABLE ROW LEVEL SECURITY;
DROP POLICY IF EXISTS fnz_watchlist_own ON fnz_watchlist;
CREATE POLICY fnz_watchlist_own ON fnz_watchlist FOR ALL
  USING (auth.uid() = user_id) WITH CHECK (auth.uid() = user_id);

COMMENT ON COLUMN fnz_watchlist.prezzo_iniziale IS
  'Prezzo in euro quando il titolo è entrato in lista. NULL = non ancora noto: lo scrive la pagina al primo prezzo letto.';
