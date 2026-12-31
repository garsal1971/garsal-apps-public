-- Le carte di Solstizio generate dall'IA (Edge Function solstizio-carta): una riga per giorno
-- dal 1° gennaio 2027. Nessun dato personale: l'app Solstizio non ha login, quindi righe e
-- immagini (bucket PUBBLICO solstizio-carte) si leggono con la anon key. Si scrive solo col
-- service role: RLS accesa e nessuna policy di scrittura.

CREATE TABLE IF NOT EXISTS public.slz_carte (
  giorno     date PRIMARY KEY,
  luogo      text NOT NULL,
  didascalia text NOT NULL,
  meteo      jsonb,                    -- {codice, min, max, media, nuvole, neve}; NULL = non letto
  prompt     text NOT NULL,
  modello    text,
  percorso   text,                     -- nel bucket; NULL = non ancora riuscita
  tentativi  integer NOT NULL DEFAULT 0,
  creata_il  timestamptz NOT NULL DEFAULT now()
);
ALTER TABLE public.slz_carte ENABLE ROW LEVEL SECURITY;

DROP POLICY IF EXISTS slz_carte_lettura ON public.slz_carte;
CREATE POLICY slz_carte_lettura ON public.slz_carte FOR SELECT TO anon, authenticated
  USING (percorso IS NOT NULL);
GRANT SELECT ON public.slz_carte TO anon, authenticated;

INSERT INTO storage.buckets (id, name, public) VALUES ('solstizio-carte', 'solstizio-carte', true)
ON CONFLICT (id) DO NOTHING;

-- Ogni ora: la funzione guarda il giorno di Roma e, se la carta c'è già, non fa niente. Così la
-- carta nasce poco dopo mezzanotte, un errore si riprova da sé e l'ora legale non conta.
DO $$
BEGIN
  PERFORM cron.unschedule('solstizio-carta') WHERE EXISTS (SELECT 1 FROM cron.job WHERE jobname = 'solstizio-carta');
END $$;

SELECT cron.schedule(
  'solstizio-carta',
  '5 * * * *',
  $$
  select net.http_post(
    url     := 'https://jajlmmdsjlvzgcxiiypk.supabase.co/functions/v1/solstizio-carta',
    headers := jsonb_build_object(
      'Content-Type', 'application/json',
      'Authorization', 'Bearer ' || (
        select decrypted_secret from vault.decrypted_secrets where name = 'supabase_service_role_key'
      )
    ),
    body := '{}'::jsonb,
    timeout_milliseconds := 120000
  );
  $$
);
