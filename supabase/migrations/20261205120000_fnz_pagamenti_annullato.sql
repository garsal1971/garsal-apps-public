-- fnz_pagamenti.stato ammette anche 'annullato' (pagamento o bolletta annullati).
-- Una riga annullata resta in tabella: la pagina la mostra sbiadita e fuori dal totale.
DO $$
DECLARE c text;
BEGIN
  FOR c IN SELECT conname FROM pg_constraint
           WHERE conrelid = 'public.fnz_pagamenti'::regclass AND contype = 'c'
             AND pg_get_constraintdef(oid) ILIKE '%stato%'
  LOOP
    EXECUTE format('ALTER TABLE public.fnz_pagamenti DROP CONSTRAINT %I', c);
  END LOOP;
END $$;

ALTER TABLE public.fnz_pagamenti
  ADD CONSTRAINT fnz_pagamenti_stato_check CHECK (stato IN ('pagato', 'da_pagare', 'annullato'));
