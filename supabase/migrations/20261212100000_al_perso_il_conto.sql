-- 🤷 «Ho perso il conto»: un giorno (passato o oggi) marcato così vale almeno il 110 % del suo
-- target — le righe segnate se sono di più. È il caso di chi ha segnato qualcosa e poi ha smesso:
-- senza, quelle poche righe varrebbero come una giornata leggera.
--
-- Il flag vive in `al_days.perso_conto` e si scrive SOLO con `al_imposta_perso_conto`, che come
-- `al_imposta_digiuno` congela prima il target. I due flag si escludono: accenderne uno spegne
-- l'altro. In `al_conto` la riga porta `persoConto`.

ALTER TABLE public.al_days ADD COLUMN IF NOT EXISTS perso_conto boolean NOT NULL DEFAULT false;

CREATE OR REPLACE FUNCTION public.al_imposta_perso_conto(p_giorno date, p_perso boolean)
RETURNS jsonb
LANGUAGE plpgsql VOLATILE SECURITY INVOKER SET search_path = public
AS $$
DECLARE
  t jsonb;
BEGIN
  IF auth.uid() IS NULL THEN RETURN jsonb_build_object('ok', false, 'error', 'serve un login'); END IF;
  t := al_congela_giorno(p_giorno);
  IF NOT EXISTS (SELECT 1 FROM al_days WHERE user_id = auth.uid() AND day = p_giorno) THEN
    RETURN jsonb_build_object('ok', false,
      'error', COALESCE(t->>'error', 'target del giorno non calcolabile'));
  END IF;
  UPDATE al_days SET perso_conto = COALESCE(p_perso, false),
                     digiuno = CASE WHEN COALESCE(p_perso, false) THEN false ELSE digiuno END,
                     updated_at = now()
   WHERE user_id = auth.uid() AND day = p_giorno;
  RETURN jsonb_build_object('ok', true, 'giorno', p_giorno, 'persoConto', COALESCE(p_perso, false));
END $$;

REVOKE ALL ON FUNCTION public.al_imposta_perso_conto(date, boolean) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION public.al_imposta_perso_conto(date, boolean) TO authenticated;

-- al_imposta_digiuno: com'era, più lo spegnimento di «ho perso il conto».
CREATE OR REPLACE FUNCTION public.al_imposta_digiuno(p_giorno date, p_digiuno boolean)
RETURNS jsonb
LANGUAGE plpgsql VOLATILE SECURITY INVOKER SET search_path = public
AS $$
DECLARE
  t jsonb;
BEGIN
  IF auth.uid() IS NULL THEN RETURN jsonb_build_object('ok', false, 'error', 'serve un login'); END IF;
  t := al_congela_giorno(p_giorno);
  IF NOT EXISTS (SELECT 1 FROM al_days WHERE user_id = auth.uid() AND day = p_giorno) THEN
    RETURN jsonb_build_object('ok', false,
      'error', COALESCE(t->>'error', 'target del giorno non calcolabile'));
  END IF;
  UPDATE al_days SET digiuno = COALESCE(p_digiuno, false),
                     perso_conto = CASE WHEN COALESCE(p_digiuno, false) THEN false ELSE perso_conto END,
                     updated_at = now()
   WHERE user_id = auth.uid() AND day = p_giorno;
  RETURN jsonb_build_object('ok', true, 'giorno', p_giorno, 'digiuno', COALESCE(p_digiuno, false));
END $$;

-- al_conto: com'era in 20261210120000_al_incoerenze.sql, più «ho perso il conto».
CREATE OR REPLACE FUNCTION public.al_conto(p_oggi date)
RETURNS jsonb
LANGUAGE plpgsql STABLE SECURITY INVOKER SET search_path = public
AS $$
DECLARE
  STORICO constant int := 120;
  v_ctx jsonb := al_contesto();
  v_ms jsonb := COALESCE(v_ctx->'ms', '[]'::jsonb);
  n int := jsonb_array_length(COALESCE(v_ctx->'ms', '[]'::jsonb));
  v_ob jsonb := v_ctx->'ob';
  v_tratti jsonb := al_tratti(v_ctx, p_oggi);
  v_da date := p_oggi - STORICO;
  v_a date := p_oggi + 62;
  v_giorni jsonb := '{}'::jsonb;
  v_calc jsonb; v_tgt jsonb;
  g date;
  v_primo date; v_ultimo date; v_primo_vero date; v_arco jsonb;
  v_righe jsonb := '[]'::jsonb; v_kcal numeric; v_nrighe int; v_t numeric; v_scarto numeric;
  v_saldo numeric := 0; v_fut int := 0; v_al numeric := 0; v_base numeric;
  v_out jsonb := '[]'::jsonb; r jsonb;
  -- I giorni marcati digiuno: letti una volta sola, non giorno per giorno.
  v_digiuni date[] := ARRAY(SELECT d.day FROM al_days d WHERE d.user_id = auth.uid() AND d.digiuno);
  v_digiuno boolean; v_presunto boolean;
  -- I giorni marcati «ho perso il conto»: anche loro letti una volta sola.
  v_persi date[] := ARRAY(SELECT d.day FROM al_days d WHERE d.user_id = auth.uid() AND d.perso_conto);
  v_perso boolean;
  v_incoerente boolean; v_kcal_vero numeric; v_next numeric; v_arr jsonb; i int;
  PRESUNTO_PCT constant numeric := 1.10;
BEGIN
  -- Il conto di ogni giorno della finestra.
  g := v_da;
  WHILE g <= v_a LOOP
    v_calc := al_calcola_target_ctx(v_ctx, g);
    -- Il congelato se c'è, altrimenti lo stesso conto appena fatto: rifarlo costava il doppio.
    v_tgt := NULL;
    IF g <= p_oggi THEN v_tgt := al_congelato(v_ctx, g); END IF;
    v_tgt := COALESCE(v_tgt, v_calc || jsonb_build_object('congelato', false));
    v_giorni := v_giorni || jsonb_build_object(g::text, jsonb_build_object(
      'calcolato', v_calc, 'target', v_tgt, 'tratto', al_tratto_al(v_tratti, g)));
    g := g + 1;
  END LOOP;

  -- L'arco della dieta: i traguardi quando ci sono, altrimenti le date dell'obiettivo; il primo
  -- giorno tirato in avanti fino alla finestra.
  IF v_ob IS NOT NULL THEN
    v_primo_vero := COALESCE(CASE WHEN n > 0 THEN (v_ms->0->>'date')::date END,
                             NULLIF(v_ob->>'start_date', '')::date);
    v_ultimo := COALESCE(CASE WHEN n >= 2 THEN (v_ms->(n-1)->>'date')::date END,
                         CASE WHEN n < 2 THEN NULLIF(v_ob->>'end_date', '')::date END);
  END IF;

  IF v_primo_vero IS NOT NULL AND v_ultimo IS NOT NULL THEN
    v_primo := greatest(v_primo_vero, v_da);
    v_arco := jsonb_build_object('primo', v_primo, 'ultimo', v_ultimo,
                                 'primoVero', v_primo_vero, 'tagliato', v_primo_vero < v_da);

    -- Primo giro: quel che è già successo.
    g := v_primo;
    WHILE g <= v_ultimo LOOP
      SELECT sum(l.kcal_100g * l.grams / 100), count(*) INTO v_kcal, v_nrighe
        FROM al_log l WHERE l.user_id = auth.uid() AND l.day = g;
      IF v_nrighe = 0 THEN v_kcal := NULL; END IF;
      v_t := NULL;
      IF g <= p_oggi THEN
        -- Già nella finestra (il primo giorno dell'arco non le sta prima): si rilegge da lì.
        v_tgt := COALESCE(v_giorni->(g::text)->'target', al_target_del_giorno_ctx(v_ctx, g));
        IF (v_tgt->>'ok')::boolean THEN v_t := (v_tgt->>'kcal')::numeric; END IF;
      END IF;
      -- ⚠️ Giorno passato senza righe: digiuno = 0 kcal, altrimenti il 110 % del target.
      -- Oggi no: la giornata non è finita.
      v_digiuno := g = ANY(v_digiuni);
      v_perso := g = ANY(v_persi) AND g <= p_oggi;
      v_presunto := false;
      -- ⚠️ Incoerenza: un target ≤ 0 vuol dire un piano che chiede più di quanto si possa fare.
      -- Il giorno si sterilizza: fuori da saldo e conti, e la colonna la decide il terzo giro.
      v_incoerente := g <= p_oggi AND v_t IS NOT NULL AND v_t <= 0;
      v_kcal_vero := v_kcal;
      IF v_incoerente THEN
        v_kcal := NULL;
      ELSIF v_perso AND v_t IS NOT NULL THEN
        -- 🤷 Ho perso il conto: almeno il 110 % del target, le righe se sono di più. Vale anche oggi.
        v_kcal := greatest(COALESCE(v_kcal, 0), round(v_t * PRESUNTO_PCT));
      ELSIF v_kcal IS NULL AND g < p_oggi THEN
        IF v_digiuno THEN
          v_kcal := 0;
        ELSIF v_t IS NOT NULL THEN
          v_kcal := round(v_t * PRESUNTO_PCT);
          v_presunto := true;
        END IF;
      END IF;
      v_scarto := CASE WHEN v_kcal IS NOT NULL AND v_t IS NOT NULL THEN v_kcal - v_t END;
      -- ⚠️ Da OGGI entra solo lo sforo: un diario a metà non è un digiuno.
      IF g <= p_oggi AND v_scarto IS NOT NULL THEN
        v_saldo := v_saldo + CASE WHEN g = p_oggi THEN greatest(0, v_scarto) ELSE v_scarto END;
      END IF;
      IF g > p_oggi THEN v_fut := v_fut + 1; END IF;
      v_righe := v_righe || jsonb_build_array(jsonb_build_object(
        'giorno', g, 'kcal', v_kcal, 'target', v_t, 'scarto', v_scarto,
        'futuro', g > p_oggi, 'riporto', NULL, 'oggi', g = p_oggi,
        -- Nel futuro il peso non si trascina: sembrerebbe una previsione.
        'peso', CASE WHEN g > p_oggi THEN NULL ELSE al_peso_ctx(v_ctx, g) END,
        'pesoPiano', ps_peso_piano_al(v_ms, g), 'righe', v_nrighe,
        'digiuno', v_digiuno, 'presunto', v_presunto, 'persoConto', v_perso,
        'incoerente', v_incoerente, 'kcalVero', CASE WHEN v_incoerente THEN v_kcal_vero END));
      g := g + 1;
    END LOOP;

    -- Secondo giro: il saldo spalmato su TUTTI i giorni che restano, la stessa fetta per tutti.
    v_al := CASE WHEN v_fut > 0 THEN v_saldo / v_fut ELSE 0 END;
    FOR r IN SELECT * FROM jsonb_array_elements(v_righe) LOOP
      IF (r->>'futuro')::boolean THEN
        v_base := al_tratto_al(v_tratti, (r->>'giorno')::date);
        IF v_base IS NOT NULL THEN
          r := r || jsonb_build_object('riporto', -v_al, 'target', round(v_base - v_al));
        END IF;
      END IF;
      v_out := v_out || jsonb_build_array(r);
    END LOOP;

    -- Terzo giro, dal fondo: un giorno incoerente (target ≤ 0, anche futuro) prende il target del
    -- primo giorno COERENTE dopo di lui, e se è passato una colonna al 100 % di quel target.
    -- Il saldo non lo vede: è già stato contato senza di lui.
    v_arr := v_out; v_out := '[]'::jsonb; v_next := NULL;
    FOR i IN REVERSE jsonb_array_length(v_arr) - 1 .. 0 LOOP
      r := v_arr->i;
      IF (r->>'incoerente')::boolean
         OR ((r->>'futuro')::boolean AND (r->>'target')::numeric <= 0) THEN
        r := r || jsonb_build_object('incoerente', true, 'target', v_next, 'riporto', NULL,
                                     'scarto', NULL, 'presunto', false,
                                     'kcal', CASE WHEN (r->>'futuro')::boolean THEN NULL ELSE v_next END);
      ELSIF (r->>'target')::numeric > 0 THEN
        v_next := (r->>'target')::numeric;
      END IF;
      v_out := jsonb_build_array(r) || v_out;
    END LOOP;
  END IF;

  RETURN jsonb_build_object(
    'ok', true,
    'finestra', jsonb_build_object('da', v_da, 'a', v_a),
    'tratti', v_tratti,
    'giorni', v_giorni,
    'piano', jsonb_build_object('arco', v_arco, 'righe', v_out, 'saldo', v_saldo,
                                'restanti', v_fut, 'alGiorno', v_al));
END $$;
