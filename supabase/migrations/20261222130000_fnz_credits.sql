-- 🤝 Crediti personali: soldi prestati da me, che mi vengono restituiti a rate mensili
-- costanti con un interesse. Tabella a sé e non un tipo di `fnz_loans`: chi somma quella
-- tabella somma DEBITI, e un credito lì dentro abbasserebbe il patrimonio invece di alzarlo.
-- La rata non è una colonna: la ricava il piano (capitale, interesse annuo, numero di rate),
-- in finanza.html (`pianoCredito`) e nella gemella di save-snapshot.
CREATE TABLE IF NOT EXISTS public.fnz_credits (
  id                    uuid           PRIMARY KEY DEFAULT gen_random_uuid(),
  user_id               uuid           NOT NULL DEFAULT auth.uid() REFERENCES auth.users(id) ON DELETE CASCADE,
  name                  text           NOT NULL CHECK (length(btrim(name)) > 0),
  capitale              numeric(18, 2) NOT NULL CHECK (capitale > 0),
  interesse             numeric(10, 6) NOT NULL DEFAULT 0 CHECK (interesse >= 0),
  totale_rate           integer        NOT NULL CHECK (totale_rate BETWEEN 1 AND 600),
  giorno_prima_rata     date           NOT NULL,
  ownership_percentage  numeric(5, 2)  NOT NULL DEFAULT 100 CHECK (ownership_percentage > 0 AND ownership_percentage <= 100),
  notes                 text           NOT NULL DEFAULT '',
  created_at            timestamptz    NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS fnz_credits_user_idx ON public.fnz_credits(user_id);

ALTER TABLE public.fnz_credits ENABLE ROW LEVEL SECURITY;
DROP POLICY IF EXISTS fnz_credits_own ON public.fnz_credits;
CREATE POLICY fnz_credits_own ON public.fnz_credits FOR ALL
  USING (auth.uid() = user_id) WITH CHECK (auth.uid() = user_id);

COMMENT ON TABLE public.fnz_credits IS
  'Crediti personali: prestiti concessi, restituiti a rate mensili costanti. interesse = % annua. Il residuo entra in asset e patrimonio.';
