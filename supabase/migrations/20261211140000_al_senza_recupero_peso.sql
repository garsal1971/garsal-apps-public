-- Calorie: via il recupero dello scarto di peso dal target del giorno (11 dicembre 2026).
-- Il deficit era ritmo del tratto + (peso vero − peso di piano) × 7700 / giorni che restano: una
-- pesata storta spostava il target del giorno, e nel grafico il giorno di oggi faceva una buca
-- che i giorni futuri (target del tratto) non avevano. Ora il deficit è il solo ritmo del tratto.
-- Resta il saldo delle calorie, spalmato sui giorni che restano da `al_conto`.
-- `scartoKg` resta nella risposta (informativo), `recupero` torna NULL.
-- I target già congelati in `al_days` non si toccano.
CREATE OR REPLACE FUNCTION public.al_calcola_target_ctx(p_ctx jsonb, p_giorno date)
RETURNS jsonb
LANGUAGE plpgsql STABLE SECURITY INVOKER SET search_path = public
AS $$
DECLARE
  KCAL_PER_KG constant numeric := 7700;
  v_ms jsonb := COALESCE(p_ctx->'ms', '[]'::jsonb);
  n int := jsonb_array_length(COALESCE(p_ctx->'ms', '[]'::jsonb));
  v_ob jsonb := p_ctx->'ob';
  v_peso numeric; v_bmr numeric; v_tdee numeric;
  v_piano numeric; v_finale numeric; v_fine date; v_rim int;
  v_kg numeric; v_def numeric := 0; v_kcal numeric;
  v_seg jsonb; v_def_piano numeric; v_scarto numeric; v_rec numeric;
  v_soglia numeric; v_avviso jsonb; v_sotto boolean := false;
  i int; k int; da date; a date; gg int;
BEGIN
  IF p_ctx->>'nascita' IS NULL OR p_ctx->>'altezza' IS NULL OR p_ctx->>'sesso' IS NULL THEN
    RETURN jsonb_build_object('ok', false, 'motivo', 'profilo', 'sottoSoglia', false);
  END IF;

  v_peso := al_peso_ctx(p_ctx, p_giorno);
  IF v_peso IS NULL THEN RETURN jsonb_build_object('ok', false, 'motivo', 'peso', 'sottoSoglia', false); END IF;

  v_bmr := al_basale(p_ctx, v_peso, p_giorno);
  IF v_bmr IS NULL THEN RETURN jsonb_build_object('ok', false, 'motivo', 'profilo', 'peso', v_peso, 'sottoSoglia', false); END IF;
  v_tdee := v_bmr * (p_ctx->>'attivita')::numeric;

  -- Senza obiettivo attivo non si inventa un dimagrimento: il target è il mantenimento.
  IF v_ob IS NULL THEN
    RETURN jsonb_build_object('ok', true, 'motivo', 'mantenimento', 'kcal', v_tdee, 'bmr', v_bmr,
      'tdee', v_tdee, 'deficit', 0, 'peso', v_peso, 'sottoSoglia', false);
  END IF;

  v_piano := ps_peso_piano_al(v_ms, p_giorno);
  -- ⚠️ L'ultimo traguardo vale come peso finale solo se i traguardi sono almeno DUE.
  v_finale := CASE WHEN n >= 2 THEN (v_ms->(n-1)->>'weight')::numeric
                   ELSE NULLIF(v_ob->>'end_weight', '')::numeric END;
  v_fine := COALESCE(NULLIF(v_ob->>'end_date', '')::date,
                     CASE WHEN n > 0 THEN (v_ms->(n-1)->>'date')::date END);
  -- Almeno un giorno: a fine obiettivo si dividerebbe per zero.
  v_rim := CASE WHEN v_fine IS NULL THEN NULL ELSE greatest(1, v_fine - p_giorno) END;

  IF v_finale IS NULL OR v_rim IS NULL THEN
    RETURN jsonb_build_object('ok', true, 'motivo', 'mantenimento', 'kcal', v_tdee, 'bmr', v_bmr,
      'tdee', v_tdee, 'deficit', 0, 'peso', v_peso, 'pesoPiano', v_piano, 'pesoFinale', v_finale,
      'giorniRimasti', v_rim, 'sottoSoglia', false);
  END IF;

  v_kg := greatest(0, v_peso - v_finale);

  -- Il tratto del piano che contiene il giorno (NULL senza curva o a piano finito).
  IF n >= 2 AND p_giorno < (v_ms->(n-1)->>'date')::date THEN
    i := 0;
    FOR k IN 0 .. n - 2 LOOP
      IF p_giorno >= (v_ms->k->>'date')::date AND p_giorno < (v_ms->(k+1)->>'date')::date THEN
        i := k; EXIT;
      END IF;
    END LOOP;
    da := (v_ms->i->>'date')::date;
    a  := (v_ms->(i+1)->>'date')::date;
    gg := a - da;
    IF gg <> 0 THEN
      v_seg := jsonb_build_object(
        'inizio', da, 'fine', a,
        'pesoInizio', (v_ms->i->>'weight')::numeric, 'pesoFine', (v_ms->(i+1)->>'weight')::numeric,
        'giorni', gg, 'numero', i + 1, 'quanti', n - 1,
        'kgAlGiorno', ((v_ms->i->>'weight')::numeric - (v_ms->(i+1)->>'weight')::numeric) / gg);
    END IF;
  END IF;

  IF v_seg IS NOT NULL AND v_piano IS NOT NULL THEN
    -- Il solo ritmo del tratto: niente recupero dello scarto di peso (tolto l'11/12/2026).
    v_def_piano := (v_seg->>'kgAlGiorno')::numeric * KCAL_PER_KG;
    v_scarto := v_peso - v_piano;
    v_rec := NULL;
    v_def := greatest(0, v_def_piano);
  ELSE
    v_def := v_kg * KCAL_PER_KG / v_rim;
  END IF;

  -- Senza pavimenti: se il piano chiede troppo, si vede.
  v_kcal := v_tdee - v_def;

  -- ⚠️ Solo un avviso, e il testo lo scrivono le app: qui il codice e i numeri.
  v_soglia := CASE p_ctx->>'sesso' WHEN 'M' THEN 1500 WHEN 'F' THEN 1200 ELSE 1500 END;
  IF v_kcal <= 0 THEN
    v_sotto := true;  v_avviso := jsonb_build_object('codice', 'negativo', 'soglia', v_soglia);
  ELSIF v_kcal < v_soglia THEN
    v_sotto := true;  v_avviso := jsonb_build_object('codice', 'sotto_soglia', 'soglia', v_soglia);
  ELSIF v_def > 1000 THEN
    v_avviso := jsonb_build_object('codice', 'deficit_alto', 'soglia', v_soglia);
  END IF;

  RETURN jsonb_build_object(
    'ok', true, 'motivo', CASE WHEN v_kg > 0 THEN 'obiettivo' ELSE 'raggiunto' END,
    'kcal', v_kcal, 'bmr', v_bmr, 'tdee', v_tdee, 'deficit', v_def,
    'peso', v_peso, 'pesoPiano', v_piano, 'pesoFinale', v_finale,
    'giorniRimasti', v_rim, 'kgDaPerdere', v_kg,
    'segmento', v_seg, 'deficitPiano', v_def_piano, 'scartoKg', v_scarto, 'recupero', v_rec,
    'sottoSoglia', v_sotto, 'avviso', v_avviso);
END $$;
