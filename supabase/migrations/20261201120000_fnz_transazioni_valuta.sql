-- Transazioni in valuta estera.
--
-- `price` e `commission` restano in EURO: li leggono fnz_posizioni, fnz_liquidita,
-- save-snapshot e le pagine ospiti, e così nessuno di loro cambia. Accanto si archivia
-- da dove viene quel prezzo: la valuta, il prezzo scritto in quella valuta e il cambio
-- (euro per 1 unità) con cui è stato convertito. price = prezzo_valuta × cambio.
-- NULL su tutte e tre = transazione scritta in euro, come tutte quelle di prima.
ALTER TABLE fnz_transactions
  ADD COLUMN IF NOT EXISTS valuta        text,
  ADD COLUMN IF NOT EXISTS prezzo_valuta numeric,
  ADD COLUMN IF NOT EXISTS cambio        numeric;

DO $$
BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'fnz_transactions_valuta_ok') THEN
    ALTER TABLE fnz_transactions ADD CONSTRAINT fnz_transactions_valuta_ok CHECK (
      (valuta IS NULL AND prezzo_valuta IS NULL AND cambio IS NULL)
      OR (valuta ~ '^[A-Z]{3}$' AND valuta <> 'EUR'
          AND prezzo_valuta IS NOT NULL AND prezzo_valuta >= 0
          AND cambio IS NOT NULL AND cambio > 0)
    );
  END IF;
END $$;
