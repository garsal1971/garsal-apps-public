-- Avviso dei rialzi del «lotto da vendere» (Edge Function lotto-rialzi).
-- Ogni 30 minuti nei giorni feriali, 13:03-21:33 UTC: copre la borsa USA con e senza ora
-- legale; fuori orario (e nelle festività) la funzione lo vede da Yahoo e non fa niente.
-- I titoli NON stanno qui: cm_settings.lotto_rialzi, scritta a mano (la repo è pubblica).
DO $$
BEGIN
  PERFORM cron.unschedule('lotto-rialzi') WHERE EXISTS (SELECT 1 FROM cron.job WHERE jobname = 'lotto-rialzi');
END $$;

SELECT cron.schedule(
  'lotto-rialzi',
  '3,33 13-21 * * 1-5',
  $$
  select net.http_post(
    url     := 'https://jajlmmdsjlvzgcxiiypk.supabase.co/functions/v1/lotto-rialzi',
    headers := jsonb_build_object(
      'Content-Type', 'application/json',
      'Authorization', 'Bearer ' || (
        select decrypted_secret from vault.decrypted_secrets where name = 'supabase_service_role_key'
      )
    ),
    body := '{}'::jsonb,
    timeout_milliseconds := 60000
  );
  $$
);
