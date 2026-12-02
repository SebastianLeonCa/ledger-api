-- Reconciliación después de la carga (mismas consultas que ReconciliationService).
-- Uso: docker compose exec -T postgres psql -U ledger -d ledger -f - < load-tests/reconcile.sql
SELECT 'cuentas con saldo != suma de postings' AS chequeo, count(*) AS discrepancias
FROM (SELECT a.id FROM accounts a LEFT JOIN postings p ON p.account_id = a.id
      GROUP BY a.id, a.balance HAVING a.balance <> COALESCE(SUM(p.amount), 0)) x
UNION ALL
SELECT 'monedas cuya suma global != 0', count(*)
FROM (SELECT currency FROM postings GROUP BY currency HAVING SUM(amount) <> 0) y
UNION ALL
SELECT 'asientos que no suman 0', count(*)
FROM (SELECT journal_entry_id FROM postings GROUP BY journal_entry_id HAVING SUM(amount) <> 0) z;
