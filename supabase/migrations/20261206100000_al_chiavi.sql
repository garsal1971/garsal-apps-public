-- ============================================================================
-- al_chiavi — le chiavi con cui Claude registra un alimento da questa chat
-- (Edge Function `al-registra`) senza passare dal connettore Supabase, che chiede
-- una conferma a mano per ogni INSERT. Stesso schema di `pag_chiavi`/`amz_chiavi`.
--
-- ⚠️ Nessun dato qui: la repo è pubblica. Il token si crea a mano con
-- `al_chiave_crea()` e non si committa.
-- ============================================================================

CREATE TABLE IF NOT EXISTS al_chiavi (
  token        text PRIMARY KEY,
  user_id      uuid NOT NULL REFERENCES auth.users(id) ON DELETE CASCADE,
  nome         text NOT NULL DEFAULT 'Claude',
  created_at   timestamptz NOT NULL DEFAULT now(),
  ultimo_uso   timestamptz
);
ALTER TABLE al_chiavi ENABLE ROW LEVEL SECURITY;
DROP POLICY IF EXISTS al_chiavi_lettura ON al_chiavi;
CREATE POLICY al_chiavi_lettura ON al_chiavi FOR SELECT USING (user_id = auth.uid());
DROP POLICY IF EXISTS al_chiavi_revoca ON al_chiavi;
CREATE POLICY al_chiavi_revoca ON al_chiavi FOR DELETE USING (user_id = auth.uid());

-- Crea una chiave per l'utente loggato (o, dal service role / SQL, per p_user).
CREATE OR REPLACE FUNCTION al_chiave_crea(p_nome text DEFAULT NULL, p_user uuid DEFAULT NULL)
RETURNS jsonb
LANGUAGE plpgsql SECURITY DEFINER
SET search_path = public
AS $$
DECLARE
  v_user  uuid := COALESCE(auth.uid(), p_user);
  v_token text := 'al_' || replace(gen_random_uuid()::text || gen_random_uuid()::text, '-', '');
BEGIN
  IF v_user IS NULL THEN RETURN jsonb_build_object('ok', false, 'error', 'utente mancante'); END IF;
  IF auth.uid() IS NOT NULL AND p_user IS NOT NULL AND p_user <> auth.uid() THEN
    RETURN jsonb_build_object('ok', false, 'error', 'utente non ammesso');
  END IF;
  INSERT INTO al_chiavi (token, user_id, nome)
  VALUES (v_token, v_user, COALESCE(NULLIF(btrim(p_nome), ''), 'Claude'));
  RETURN jsonb_build_object('ok', true, 'token', v_token);
END;
$$;
REVOKE ALL ON FUNCTION al_chiave_crea(text, uuid) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION al_chiave_crea(text, uuid) TO authenticated, service_role;

-- Di chi è il token? Solo per la Edge Function (service role).
CREATE OR REPLACE FUNCTION al__utente(p_token text)
RETURNS uuid
LANGUAGE plpgsql SECURITY DEFINER
SET search_path = public
AS $$
DECLARE v_user uuid;
BEGIN
  UPDATE al_chiavi SET ultimo_uso = now() WHERE token = p_token RETURNING user_id INTO v_user;
  RETURN v_user;
END;
$$;
REVOKE ALL ON FUNCTION al__utente(text) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION al__utente(text) TO service_role;
