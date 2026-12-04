-- ============================================================================
-- 🧾 Pagamenti letti da Gmail.
--
-- Li scrive l'attività programmata del sabato mattina, che passa la casella di
-- Gmail e ne ricava ricevute, conferme di pagamento, fatture saldate, bollette,
-- F24 e avvisi PagoPA (l'e-commerce resta fuori: lo coprono Scorte Amazon e i
-- movimenti delle carte). Una riga per mail: `mail_id` è la chiave che impedisce
-- di riscrivere due volte lo stesso pagamento quando le finestre di lettura si
-- sovrappongono.
--
-- La copia della ricevuta (il PDF allegato, o il testo della mail) sta nel
-- bucket PRIVATO `pagamenti-ricevute`, in `<user_id>/<mail_id>/<file>`; la carica
-- la Edge Function `pagamenti-ricevuta`, che riconosce l'attività dal token di
-- `pag_chiavi` (come `amz_chiavi`) e scrive `ricevuta_path`.
--
-- ⚠️ Nessun dato in questa migration: la repo è pubblica. Il token della chiave
-- si crea a mano con `pag_chiave_crea()` e non si committa.
--
-- `stato`: 'pagato' (ricevuta, pagamento avvenuto) | 'da_pagare' (bolletta o
-- avviso con scadenza, non ancora pagato). `data_pagamento` NULL = non pagato o
-- non detto, non «zero»; lo stesso per `data_scadenza`.
-- ============================================================================

CREATE TABLE IF NOT EXISTS fnz_pagamenti (
  id              uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  user_id         uuid NOT NULL DEFAULT auth.uid() REFERENCES auth.users(id) ON DELETE CASCADE,
  mail_id         text NOT NULL,
  oggetto         text NOT NULL CHECK (length(btrim(oggetto)) > 0),
  beneficiario    text,
  importo         numeric,
  valuta          text NOT NULL DEFAULT 'EUR',
  data_pagamento  date,
  data_scadenza   date,
  metodo          text,
  tipo            text NOT NULL DEFAULT 'ricevuta' CHECK (tipo IN ('ricevuta', 'bolletta')),
  stato           text NOT NULL DEFAULT 'pagato'   CHECK (stato IN ('pagato', 'da_pagare')),
  ricevuta_path   text,
  mail_oggetto    text,
  mail_mittente   text,
  mail_data       date,
  note            text,
  created_at      timestamptz NOT NULL DEFAULT now(),
  updated_at      timestamptz NOT NULL DEFAULT now(),
  UNIQUE (user_id, mail_id)
);

CREATE INDEX IF NOT EXISTS fnz_pagamenti_data
  ON fnz_pagamenti (user_id, COALESCE(data_pagamento, data_scadenza, mail_data) DESC);

ALTER TABLE fnz_pagamenti ENABLE ROW LEVEL SECURITY;
DROP POLICY IF EXISTS fnz_pagamenti_own ON fnz_pagamenti;
CREATE POLICY fnz_pagamenti_own ON fnz_pagamenti FOR ALL
  USING (auth.uid() = user_id) WITH CHECK (auth.uid() = user_id);

COMMENT ON TABLE fnz_pagamenti IS
  'Pagamenti letti da Gmail dall''attività programmata del sabato. Una riga per mail (mail_id unico). Ricevuta nel bucket privato pagamenti-ricevute.';

-- ── le chiavi dell'attività programmata ─────────────────────────────────────
CREATE TABLE IF NOT EXISTS pag_chiavi (
  token        text PRIMARY KEY,
  user_id      uuid NOT NULL REFERENCES auth.users(id) ON DELETE CASCADE,
  nome         text NOT NULL DEFAULT 'Attività programmata',
  created_at   timestamptz NOT NULL DEFAULT now(),
  ultimo_uso   timestamptz
);
ALTER TABLE pag_chiavi ENABLE ROW LEVEL SECURITY;
DROP POLICY IF EXISTS pag_chiavi_lettura ON pag_chiavi;
CREATE POLICY pag_chiavi_lettura ON pag_chiavi FOR SELECT USING (user_id = auth.uid());
DROP POLICY IF EXISTS pag_chiavi_revoca ON pag_chiavi;
CREATE POLICY pag_chiavi_revoca ON pag_chiavi FOR DELETE USING (user_id = auth.uid());

-- Crea una chiave per l'utente loggato (o, dal service role / SQL, per p_user).
CREATE OR REPLACE FUNCTION pag_chiave_crea(p_nome text DEFAULT NULL, p_user uuid DEFAULT NULL)
RETURNS jsonb
LANGUAGE plpgsql SECURITY DEFINER
SET search_path = public
AS $$
DECLARE
  v_user  uuid := COALESCE(auth.uid(), p_user);
  v_token text := 'pag_' || replace(gen_random_uuid()::text || gen_random_uuid()::text, '-', '');
BEGIN
  IF v_user IS NULL THEN RETURN jsonb_build_object('ok', false, 'error', 'utente mancante'); END IF;
  IF auth.uid() IS NOT NULL AND p_user IS NOT NULL AND p_user <> auth.uid() THEN
    RETURN jsonb_build_object('ok', false, 'error', 'utente non ammesso');
  END IF;
  INSERT INTO pag_chiavi (token, user_id, nome)
  VALUES (v_token, v_user, COALESCE(NULLIF(btrim(p_nome), ''), 'Attività programmata'));
  RETURN jsonb_build_object('ok', true, 'token', v_token);
END;
$$;
REVOKE ALL ON FUNCTION pag_chiave_crea(text, uuid) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION pag_chiave_crea(text, uuid) TO authenticated, service_role;

-- Di chi è il token? Solo per la Edge Function (service role): restituisce un uuid.
CREATE OR REPLACE FUNCTION pag__utente(p_token text)
RETURNS uuid
LANGUAGE plpgsql SECURITY DEFINER
SET search_path = public
AS $$
DECLARE v_user uuid;
BEGIN
  UPDATE pag_chiavi SET ultimo_uso = now() WHERE token = p_token RETURNING user_id INTO v_user;
  RETURN v_user;
END;
$$;
REVOKE ALL ON FUNCTION pag__utente(text) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION pag__utente(text) TO service_role;

-- ── il bucket delle ricevute (privato) ───────────────────────────────────────
-- ⚠️ Non fatale: se il ruolo della migration non scrive in storage, il bucket lo
-- crea la Edge Function al primo caricamento (assicuraBucket).
DO $$
BEGIN
  INSERT INTO storage.buckets (id, name, public, file_size_limit)
  VALUES ('pagamenti-ricevute', 'pagamenti-ricevute', false, 15728640)
  ON CONFLICT (id) DO NOTHING;

  DROP POLICY IF EXISTS pagamenti_ricevute_lettura ON storage.objects;
  CREATE POLICY pagamenti_ricevute_lettura ON storage.objects FOR SELECT
    USING (bucket_id = 'pagamenti-ricevute' AND (storage.foldername(name))[1] = auth.uid()::text);
  DROP POLICY IF EXISTS pagamenti_ricevute_cancella ON storage.objects;
  CREATE POLICY pagamenti_ricevute_cancella ON storage.objects FOR DELETE
    USING (bucket_id = 'pagamenti-ricevute' AND (storage.foldername(name))[1] = auth.uid()::text);
EXCEPTION WHEN OTHERS THEN
  RAISE NOTICE 'bucket pagamenti-ricevute: %', SQLERRM;
END $$;
