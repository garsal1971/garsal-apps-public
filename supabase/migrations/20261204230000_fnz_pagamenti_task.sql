-- ============================================================================
-- 🧾 Pagamenti → 📌 task.
--
-- Da finanza.html → 🧾 Pagamenti, su un pagamento «da pagare» il pulsante
-- «📌 Crea task» crea in Tasks un task singolo alla data di scadenza. `task_id`
-- dice quale, così il pulsante non ne crea due.
--
-- ⚠️ Nessuna FOREIGN KEY verso ts_tasks: quella tabella non sta in nessuna
-- migration (nasce a mano in produzione), e una FK farebbe fallire il db push
-- su un database nuovo. Un task cancellato lascia qui un id che non punta a
-- niente: la pagina lo controlla e torna a offrire il pulsante.
--
-- La categoria condivisa «Pagamenti» nasce qui se non c'è (nome unico senza
-- badare a maiuscole, come vuole uq_cm_categories_nome). Si gestisce poi da
-- AppSphere → 🏷️ Categorie, come tutte le altre.
-- ============================================================================

ALTER TABLE fnz_pagamenti ADD COLUMN IF NOT EXISTS task_id uuid;

INSERT INTO cm_categories (name, icon, color, show_in_dashboard)
SELECT 'Pagamenti', '🧾', '#0E7490', false
WHERE NOT EXISTS (SELECT 1 FROM cm_categories WHERE lower(btrim(name)) = 'pagamenti');
