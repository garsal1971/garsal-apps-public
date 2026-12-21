-- Le due RPC che Smart Block chiama con la sola anon key accettavano qualunque id di
-- transazione: chi lo conosceva poteva ricategorizzare le spese. Ora rispondono solo per una
-- transazione che sta in un blocco Smart Block di Spese Famiglia ancora in coda.
-- Stesso corpo di prima (20260724190000 / 20260726143000) più la guardia.

create or replace function ca_smart_block_set_category(p_transaction_id uuid, p_category_id uuid)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
  v_tx ca_transactions;
  v_key text;
  v_merchant_map_id uuid;
begin
  select * into v_tx from ca_transactions where id = p_transaction_id;
  if v_tx is null then
    return jsonb_build_object('ok', false, 'error', 'transazione non trovata');
  end if;

  -- Guardia: la anon key basta a chiamare questa funzione, quindi si accetta solo una
  -- transazione che sta davvero in un blocco Smart Block di Spese Famiglia ancora in coda
  -- (pending o sent). Stessa idea di pv_smart_block_complete.
  if not exists (
    select 1 from cm_notification_queue q
     where q.app = 'cost_analysis' and q.channel = 'smart_block'
       and q.status in ('pending', 'sent')
       and q.user_id = v_tx.user_id
       and q.metadata -> 'cost_analysis' -> 'transactions'
           @> jsonb_build_array(jsonb_build_object('id', p_transaction_id::text))
  ) then
    return jsonb_build_object('ok', false, 'error', 'transazione non in coda');
  end if;

  if not exists (select 1 from ca_categories where id = p_category_id and user_id = v_tx.user_id) then
    return jsonb_build_object('ok', false, 'error', 'categoria non valida');
  end if;

  delete from ca_transaction_categories where transaction_id = p_transaction_id;
  insert into ca_transaction_categories (transaction_id, category_id, source)
    values (p_transaction_id, p_category_id, 'manual');

  -- Apprendimento merchant (stessa normalizzazione di normalizeMerchant() in cost-analysis.html):
  -- le prossime transazioni dello stesso merchant verranno categorizzate automaticamente.
  v_key := btrim(
    regexp_replace(
      regexp_replace(upper(btrim(coalesce(v_tx.description, ''))), '[[:space:]]+', ' ', 'g'),
      '[*#]?[[:space:]]*[0-9]{3,}$', ''
    )
  );
  if v_key <> '' then
    select id into v_merchant_map_id from ca_merchant_map where user_id = v_tx.user_id and merchant_key = v_key;
    if v_merchant_map_id is null then
      insert into ca_merchant_map (user_id, merchant_key) values (v_tx.user_id, v_key) returning id into v_merchant_map_id;
    else
      update ca_merchant_map set updated_at = now() where id = v_merchant_map_id;
    end if;
    delete from ca_merchant_map_categories where merchant_map_id = v_merchant_map_id;
    insert into ca_merchant_map_categories (merchant_map_id, category_id) values (v_merchant_map_id, p_category_id);
  end if;

  return jsonb_build_object('ok', true);
end;
$$;

grant execute on function ca_smart_block_set_category(uuid, uuid) to anon, authenticated;

create or replace function ca_smart_block_create_subcategory(p_transaction_id uuid, p_parent_id uuid, p_name text)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
  v_tx      ca_transactions;
  v_parent  ca_categories;
  v_name    text := btrim(coalesce(p_name, ''));
  v_new_id  uuid;
begin
  select * into v_tx from ca_transactions where id = p_transaction_id;
  if v_tx is null then
    return jsonb_build_object('ok', false, 'error', 'transazione non trovata');
  end if;

  -- Guardia: la anon key basta a chiamare questa funzione, quindi si accetta solo una
  -- transazione che sta davvero in un blocco Smart Block di Spese Famiglia ancora in coda
  -- (pending o sent). Stessa idea di pv_smart_block_complete.
  if not exists (
    select 1 from cm_notification_queue q
     where q.app = 'cost_analysis' and q.channel = 'smart_block'
       and q.status in ('pending', 'sent')
       and q.user_id = v_tx.user_id
       and q.metadata -> 'cost_analysis' -> 'transactions'
           @> jsonb_build_array(jsonb_build_object('id', p_transaction_id::text))
  ) then
    return jsonb_build_object('ok', false, 'error', 'transazione non in coda');
  end if;

  if v_name = '' then
    return jsonb_build_object('ok', false, 'error', 'nome mancante');
  end if;

  select * into v_parent from ca_categories where id = p_parent_id and user_id = v_tx.user_id;
  if v_parent is null then
    return jsonb_build_object('ok', false, 'error', 'categoria principale non valida');
  end if;
  if v_parent.parent_id is not null then
    return jsonb_build_object('ok', false, 'error', 'la categoria scelta non è una principale');
  end if;

  insert into ca_categories (user_id, parent_id, name, icon, color, excluded_from_totals, visible_in_app)
    values (v_tx.user_id, p_parent_id, v_name, null, null, false, true)
    returning id into v_new_id;

  return jsonb_build_object('ok', true, 'id', v_new_id);
end;
$$;

grant execute on function ca_smart_block_create_subcategory(uuid, uuid, text) to anon, authenticated;
