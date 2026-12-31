-- Le carte raccolte in Almanacco (l'APK Solstizio), una riga per carta: la copia che permette di
-- ritrovarle dopo una disinstallazione o su un telefono nuovo. L'app non ha login: la raccolta è
-- di un CODICE segreto generato dal telefono, che è la sola credenziale. ⚠️ RLS accesa e nessuna
-- policy: con la anon key la tabella non si legge né si scrive, si passa dalle due funzioni.
-- ⚠️ Nessuna funzione cancella: una carta raccolta non si perde per una chiamata sbagliata.

CREATE TABLE IF NOT EXISTS public.slz_raccolte (
  codice      text NOT NULL,
  giorno      date NOT NULL,
  stile       text NOT NULL CHECK (stile IN ('CLASSICO','TAROCCHI','OPERA','BOLOGNA')),
  opera       text,                     -- l'id dell'opera, per le carte-opera
  temperature jsonb,                    -- la fotografia del tempo di quel giorno
  raccolta_il timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (codice, giorno)
);
ALTER TABLE public.slz_raccolte ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON public.slz_raccolte FROM anon, authenticated;

-- Il codice è di 12 caratteri senza quelli che si confondono (0/O, 1/I).
CREATE OR REPLACE FUNCTION public.slz_raccolta_salva(p_codice text, p_carte jsonb)
RETURNS integer LANGUAGE plpgsql SECURITY DEFINER SET search_path = public AS $$
DECLARE v_n integer;
BEGIN
  IF p_codice IS NULL OR p_codice !~ '^[A-HJ-NP-Z2-9]{12}$' THEN RAISE EXCEPTION 'codice non valido'; END IF;
  IF jsonb_typeof(p_carte) IS DISTINCT FROM 'array' OR jsonb_array_length(p_carte) > 1000 THEN RAISE EXCEPTION 'elenco non valido'; END IF;
  INSERT INTO slz_raccolte AS r (codice, giorno, stile, opera, temperature)
  SELECT DISTINCT ON (c.giorno) p_codice, c.giorno, c.stile, left(c.opera, 60),
         CASE WHEN jsonb_typeof(c.temperature) = 'object' AND length(c.temperature::text) < 500 THEN c.temperature END
    FROM jsonb_to_recordset(p_carte) AS c(giorno date, stile text, opera text, temperature jsonb)
   WHERE c.giorno BETWEEN DATE '2026-01-01' AND (now() AT TIME ZONE 'Europe/Rome')::date
  -- Quel che c'è resta: si riempie solo quello che mancava.
  ON CONFLICT (codice, giorno) DO UPDATE
     SET opera = COALESCE(r.opera, excluded.opera), temperature = COALESCE(r.temperature, excluded.temperature);
  SELECT count(*) INTO v_n FROM slz_raccolte WHERE codice = p_codice;
  RETURN v_n;
END $$;

CREATE OR REPLACE FUNCTION public.slz_raccolta_leggi(p_codice text)
RETURNS jsonb LANGUAGE sql STABLE SECURITY DEFINER SET search_path = public AS $$
  SELECT COALESCE(jsonb_agg(jsonb_build_object('giorno', giorno, 'stile', stile, 'opera', opera, 'temperature', temperature)
                            ORDER BY giorno), '[]'::jsonb)
    FROM slz_raccolte WHERE codice = p_codice;
$$;

REVOKE ALL ON FUNCTION public.slz_raccolta_salva(text, jsonb), public.slz_raccolta_leggi(text) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION public.slz_raccolta_salva(text, jsonb), public.slz_raccolta_leggi(text) TO anon, authenticated, service_role;
