-- 💶 Incassi dei crediti personali: una riga per bonifico ricevuto. Da qui in poi il residuo di
-- un credito scende per quel che è arrivato davvero, non perché è passata la scadenza.
-- Li scrive sal-sync leggendo il Conto Personale (sal_transaction_id = il movimento), oppure si
-- aggiungono a mano da Finanza (sal_transaction_id NULL).
-- escluso = true: agganciato per sbaglio. La riga resta, o la lettura dopo la rimetterebbe.
CREATE TABLE IF NOT EXISTS public.fnz_credit_payments (
  id                  uuid           PRIMARY KEY DEFAULT gen_random_uuid(),
  user_id             uuid           NOT NULL DEFAULT auth.uid() REFERENCES auth.users(id) ON DELETE CASCADE,
  credit_id           uuid           NOT NULL REFERENCES public.fnz_credits(id) ON DELETE CASCADE,
  data                date           NOT NULL,
  importo             numeric(18, 2) NOT NULL CHECK (importo > 0),
  sal_transaction_id  uuid           UNIQUE REFERENCES public.sal_transactions(id) ON DELETE SET NULL,
  escluso             boolean        NOT NULL DEFAULT false,
  note                text           NOT NULL DEFAULT '',
  created_at          timestamptz    NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS fnz_credit_payments_credit_idx ON public.fnz_credit_payments(credit_id, data);

ALTER TABLE public.fnz_credit_payments ENABLE ROW LEVEL SECURITY;
DROP POLICY IF EXISTS fnz_credit_payments_own ON public.fnz_credit_payments;
CREATE POLICY fnz_credit_payments_own ON public.fnz_credit_payments FOR ALL
  USING (auth.uid() = user_id)
  WITH CHECK (auth.uid() = user_id
    AND EXISTS (SELECT 1 FROM public.fnz_credits c WHERE c.id = credit_id AND c.user_id = auth.uid()));

COMMENT ON TABLE public.fnz_credit_payments IS
  'Incassi dei crediti personali, dal Conto Personale (sal-sync) o a mano. escluso = agganciato per sbaglio, non conta.';

-- La lettura automatica del Conto Personale gira anche il 5: le rate scadono a inizio mese.
SELECT cron.alter_job(job_id := jobid, schedule := '13 6 5,28 * *')
  FROM cron.job WHERE jobname = 'sal-sync';
