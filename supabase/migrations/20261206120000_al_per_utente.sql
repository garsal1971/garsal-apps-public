-- Conto e congelamento del target per un utente PASSATO A MANO, per la Edge Function
-- al-registra (che si riconosce dal token di al_chiavi e non ha un login).
--
-- ⚠️ Nessuna seconda regola: le due funzioni impostano l'utente come se fosse il login
-- (request.jwt.claim.sub / request.jwt.claims, solo per questa transazione) e chiamano
-- al_conto / al_congela_giorno così come sono. Cambiando la regola, cambia lì e basta.
-- ⚠️ EXECUTE al solo service_role: con l'utente passato a mano, chiunque altro potrebbe
-- leggere o scrivere il diario di un altro.

CREATE OR REPLACE FUNCTION public.al__come_utente(p_user uuid)
RETURNS void
LANGUAGE sql VOLATILE SET search_path = public
AS $$
  SELECT set_config('request.jwt.claim.sub', p_user::text, true),
         set_config('request.jwt.claims',
                    jsonb_build_object('sub', p_user, 'role', 'authenticated')::text, true);
$$;

CREATE OR REPLACE FUNCTION public.al_conto_per(p_user uuid, p_oggi date)
RETURNS jsonb
LANGUAGE plpgsql VOLATILE SECURITY DEFINER SET search_path = public
AS $$
BEGIN
  IF p_user IS NULL THEN RETURN jsonb_build_object('ok', false, 'error', 'utente mancante'); END IF;
  PERFORM al__come_utente(p_user);
  RETURN al_conto(p_oggi);
END $$;

CREATE OR REPLACE FUNCTION public.al_congela_giorno_per(p_user uuid, p_giorno date)
RETURNS jsonb
LANGUAGE plpgsql VOLATILE SECURITY DEFINER SET search_path = public
AS $$
BEGIN
  IF p_user IS NULL THEN RETURN jsonb_build_object('ok', false, 'error', 'utente mancante'); END IF;
  PERFORM al__come_utente(p_user);
  RETURN al_congela_giorno(p_giorno);
END $$;

REVOKE ALL ON FUNCTION public.al__come_utente(uuid) FROM PUBLIC;
REVOKE ALL ON FUNCTION public.al_conto_per(uuid, date) FROM PUBLIC;
REVOKE ALL ON FUNCTION public.al_congela_giorno_per(uuid, date) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION public.al_conto_per(uuid, date) TO service_role;
GRANT EXECUTE ON FUNCTION public.al_congela_giorno_per(uuid, date) TO service_role;
