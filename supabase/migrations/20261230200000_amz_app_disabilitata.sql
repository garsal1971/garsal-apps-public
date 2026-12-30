-- Scorte Amazon disabilitata: la bolla si spegne, niente si cancella.
-- Pagina, tabelle amz_*, RPC e storico restano; per riaccenderla: active = true.
UPDATE cm_apps SET active = false WHERE html_file = 'scorte-amazon.html';
