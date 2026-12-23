-- 🤝 I prestiti di Rosa nella sua pagina (situazione-rosa.html), in sola lettura.
-- Una funzione e non due policy: le policy sono per riga, e aprendo le tabelle si leggerebbero
-- anche le note e gli incassi esclusi. Di qui escono solo i campi elencati.
-- ⚠️ Il credito si riconosce dalla PAROLA «rosa» nel nome (\m \M: «Rosanna» non passa), la stessa
-- che cerca sal-sync nel bonifico: rinominandolo senza quella parola sparisce dalla sua pagina.
CREATE OR REPLACE FUNCTION public.fnz_crediti_rosa()
RETURNS jsonb
LANGUAGE sql STABLE SECURITY DEFINER
SET search_path TO 'public'
AS $$
  SELECT coalesce(jsonb_agg(jsonb_build_object(
           'id', c.id, 'name', c.name, 'capitale', c.capitale, 'interesse', c.interesse,
           'totale_rate', c.totale_rate, 'giorno_prima_rata', c.giorno_prima_rata,
           'pagamenti', (SELECT coalesce(jsonb_agg(jsonb_build_object(
                                  'data', p.data, 'importo', p.importo,
                                  'da_conto', p.sal_transaction_id IS NOT NULL) ORDER BY p.data, p.id), '[]'::jsonb)
                           FROM fnz_credit_payments p
                          WHERE p.credit_id = c.id AND NOT p.escluso)
         ) ORDER BY c.created_at), '[]'::jsonb)
    FROM fnz_credits c
   WHERE c.user_id = public.garsal_user_id()
     AND c.name ~* '\mrosa\M'
     AND (public.has_page_access('situazione-rosa.html') OR auth.uid() = c.user_id);
$$;
REVOKE ALL ON FUNCTION public.fnz_crediti_rosa() FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.fnz_crediti_rosa() TO authenticated;
