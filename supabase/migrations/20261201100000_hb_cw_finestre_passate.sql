-- Abituati — le finestre già chiuse di «N volte in M giorni» si correggono
-- (web v9.11.0, APK 1.0.173).
--
-- Fino a qui ＋ e − valevano sulla sola finestra in corso: i pallini rossi di
-- una finestra chiusa li scrive `hb_reconcile` (`missed`, chiave
-- `w<inizio>#<n>`) e non li toglieva mai. Aggiungendo una spunta a una finestra
-- passata il rosso sarebbe rimasto, e il jolly con lui.
--
-- Ora, prima di scrivere i rossi che mancano, il giro TOGLIE quelli di troppo:
-- le righe `missed` della finestra col progressivo oltre i rossi che servono
-- adesso (N − fatte). Togliendo una spunta, il rosso in più lo aggiunge il
-- ciclo di sempre. `hb_fallimenti` poi riconta i jolly.
--
-- ⚠️ Si tocca il corpo vivo con un `replace`, come
-- `20261027100000_date_multiple_con_orario.sql`: riscrivere a mano l'intera
-- funzione vorrebbe dire ricopiare anche quel che le migration successive le
-- hanno messo dentro. Se il pezzo cercato non c'è, la migration si ferma.

DO $mig$
DECLARE
  v_oid oid;
  v_def text;
  v_new text;
  v_cerca constant text := 'FOR v_i IN (v_gia + 1) .. v_rossi LOOP';
BEGIN
  SELECT p.oid INTO v_oid
    FROM pg_proc p JOIN pg_namespace n ON n.oid = p.pronamespace
   WHERE n.nspname = 'public' AND p.proname = 'hb_reconcile';
  IF NOT FOUND THEN
    RAISE EXCEPTION 'hb_reconcile non trovata';
  END IF;

  v_def := pg_get_functiondef(v_oid);
  IF position('hb_cw_rossi_di_troppo' IN v_def) > 0 THEN
    RAISE NOTICE 'hb_reconcile già aggiornata';
    RETURN;
  END IF;

  v_new := replace(v_def, v_cerca,
'-- hb_cw_rossi_di_troppo: una finestra chiusa corretta dopo (una spunta
        -- in più) non deve tenere i rossi di prima.
        DELETE FROM hb_completions c
         WHERE c.habit_id = v_h.id
           AND c.status = ''missed''
           AND c.period_key LIKE v_prefisso || ''#%''
           AND split_part(c.period_key, ''#'', 2) ~ ''^[0-9]+$''
           AND split_part(c.period_key, ''#'', 2)::int > v_rossi;
        v_gia := LEAST(v_gia, v_rossi);

        ' || v_cerca);

  IF v_new = v_def THEN
    RAISE EXCEPTION 'hb_reconcile: ciclo dei rossi count_window non trovato';
  END IF;
  EXECUTE v_new;
END
$mig$;
