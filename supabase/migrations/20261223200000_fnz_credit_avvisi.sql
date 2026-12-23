-- 🔔 Avvisi a Rosa sui suoi prestiti (Edge Function prestiti-promemoria).
-- Una riga per avviso mandato, scritta PRIMA di mandare: lo stesso avviso non parte due volte.
-- tipo: scadenza = 3 giorni prima · pagamento = rata ricevuta · ritardo = dopo 7 giorni, una volta.
-- Solo service role: RLS accesa e nessuna policy.
CREATE TABLE IF NOT EXISTS public.fnz_credit_avvisi (
  credit_id  uuid        NOT NULL REFERENCES public.fnz_credits(id) ON DELETE CASCADE,
  rata       integer     NOT NULL CHECK (rata > 0),
  tipo       text        NOT NULL CHECK (tipo IN ('scadenza', 'pagamento', 'ritardo')),
  inviato_il timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (credit_id, rata, tipo)
);
ALTER TABLE public.fnz_credit_avvisi ENABLE ROW LEVEL SECURITY;

-- Ogni mattina: 08:07 UTC = 9:07 d'inverno, 10:07 d'estate.
SELECT cron.unschedule(jobid) FROM cron.job WHERE jobname = 'prestiti-promemoria';
SELECT cron.schedule(
  'prestiti-promemoria',
  '7 8 * * *',
  $$
  select net.http_post(
    url     := 'https://jajlmmdsjlvzgcxiiypk.supabase.co/functions/v1/prestiti-promemoria',
    headers := jsonb_build_object(
      'Content-Type', 'application/json',
      'Authorization', 'Bearer ' || (
        select decrypted_secret from vault.decrypted_secrets where name = 'supabase_service_role_key'
      )
    ),
    body := '{}'::jsonb
  );
  $$
);
