package com.sebastianleon.ledger.ledger;

import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Verifica las invariantes del ledger directamente en SQL: (1) cada saldo es igual a la suma de los
 * postings de su cuenta, (2) cada moneda suma 0 en total y (3) cada asiento suma 0.
 */
@Service
public class ReconciliationService {

  private final JdbcTemplate jdbc;

  ReconciliationService(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  /** REPEATABLE READ: las tres consultas ven la misma foto de la base aunque haya escrituras. */
  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  public ReconciliationReport reconcile() {
    List<AccountDiscrepancy> accounts =
        jdbc.query(
            """
            SELECT a.id, a.balance, COALESCE(SUM(p.amount), 0) AS postings_sum
            FROM accounts a
            LEFT JOIN postings p ON p.account_id = a.id
            GROUP BY a.id, a.balance
            HAVING a.balance <> COALESCE(SUM(p.amount), 0)
            """,
            (rs, i) ->
                new AccountDiscrepancy(
                    rs.getObject("id", UUID.class),
                    rs.getLong("balance"),
                    rs.getLong("postings_sum")));
    List<CurrencyImbalance> currencies =
        jdbc.query(
            "SELECT currency, SUM(amount) AS total FROM postings"
                + " GROUP BY currency HAVING SUM(amount) <> 0",
            (rs, i) -> new CurrencyImbalance(rs.getString("currency"), rs.getLong("total")));
    List<UUID> entries =
        jdbc.query(
            "SELECT journal_entry_id FROM postings"
                + " GROUP BY journal_entry_id HAVING SUM(amount) <> 0",
            (rs, i) -> rs.getObject("journal_entry_id", UUID.class));
    return new ReconciliationReport(accounts, currencies, entries);
  }

  public record ReconciliationReport(
      List<AccountDiscrepancy> accountDiscrepancies,
      List<CurrencyImbalance> currencyImbalances,
      List<UUID> unbalancedEntries) {

    public boolean isClean() {
      return accountDiscrepancies.isEmpty()
          && currencyImbalances.isEmpty()
          && unbalancedEntries.isEmpty();
    }

    public int discrepancyCount() {
      return accountDiscrepancies.size() + currencyImbalances.size() + unbalancedEntries.size();
    }
  }

  public record AccountDiscrepancy(UUID accountId, long balance, long postingsSum) {}

  public record CurrencyImbalance(String currency, long total) {}
}
