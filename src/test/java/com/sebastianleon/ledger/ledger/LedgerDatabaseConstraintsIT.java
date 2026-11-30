package com.sebastianleon.ledger.ledger;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sebastianleon.ledger.TestcontainersConfig;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * La base protege las invariantes del ledger aunque un bug en Java se salte las validaciones:
 * append-only, asientos balanceados, moneda del posting = moneda de la cuenta, saldos ≥ 0.
 */
@SpringBootTest
@Import(TestcontainersConfig.class)
@ActiveProfiles("test")
class LedgerDatabaseConstraintsIT {

  @Autowired JdbcTemplate jdbc;
  @Autowired TransactionTemplate tx;

  private UUID accountA;
  private UUID accountB;

  @BeforeEach
  void createAccounts() {
    accountA = createAccount("PEN");
    accountB = createAccount("PEN");
  }

  @Test
  void postingsAndEntriesAreAppendOnly() {
    UUID entry = insertDepositFromSystem(accountA, 100);

    assertThatThrownBy(
            () -> jdbc.update("update postings set amount = 1 where journal_entry_id = ?", entry))
        .isInstanceOf(DataAccessException.class)
        .rootCause()
        .hasMessageContaining("postings is append-only: UPDATE");
    assertThatThrownBy(() -> jdbc.update("delete from postings where journal_entry_id = ?", entry))
        .rootCause()
        .hasMessageContaining("postings is append-only: DELETE");
    assertThatThrownBy(() -> jdbc.update("delete from journal_entries where id = ?", entry))
        .rootCause()
        .hasMessageContaining("journal_entries is append-only: DELETE");
  }

  @Test
  void unbalancedEntryIsRejectedAtCommit() {
    assertThatThrownBy(() ->
            tx.executeWithoutResult(s -> {
              UUID entry = insertEntry();
              insertPosting(entry, accountA, -100, "PEN");
              insertPosting(entry, accountB, 99, "PEN");
            }))
        .hasMessageContaining("unbalanced");
  }

  @Test
  void postingCurrencyMustMatchAccountCurrency() {
    UUID usdAccount = createAccount("USD");
    assertThatThrownBy(() ->
            tx.executeWithoutResult(s -> {
              UUID entry = insertEntry();
              insertPosting(entry, accountA, -100, "PEN");
              insertPosting(entry, usdAccount, 100, "PEN");
            }))
        .isInstanceOf(DataAccessException.class);
  }

  @Test
  void userAccountBalanceCannotBeNegative() {
    assertThatThrownBy(() -> jdbc.update("update accounts set balance = -1 where id = ?", accountA))
        .rootCause()
        .hasMessageContaining("accounts_user_balance_non_negative");
  }

  /**
   * Asiento válido SYSTEM_FUNDING → cuenta, actualizando también los saldos: esta base la comparten
   * otros tests que corren la reconciliación global, así que no podemos dejarla descuadrada.
   */
  private UUID insertDepositFromSystem(UUID account, long amount) {
    return tx.execute(s -> {
      UUID system =
          jdbc.queryForObject(
              "select id from accounts where type = 'SYSTEM' and currency = 'PEN'", UUID.class);
      UUID entry = insertEntry();
      insertPosting(entry, system, -amount, "PEN");
      insertPosting(entry, account, amount, "PEN");
      jdbc.update("update accounts set balance = balance - ? where id = ?", amount, system);
      jdbc.update("update accounts set balance = balance + ? where id = ?", amount, account);
      return entry;
    });
  }

  private UUID insertEntry() {
    return jdbc.queryForObject(
        "insert into journal_entries (type) values ('TRANSFER') returning id", UUID.class);
  }

  private void insertPosting(UUID entry, UUID account, long amount, String currency) {
    jdbc.update(
        "insert into postings (journal_entry_id, account_id, amount, currency) values (?, ?, ?, ?)",
        entry,
        account,
        amount,
        currency);
  }

  private UUID createAccount(String currency) {
    UUID user =
        jdbc.queryForObject(
            "insert into users (email, password_hash) values (?, 'x') returning id",
            UUID.class,
            "constraints-" + UUID.randomUUID() + "@example.com");
    return jdbc.queryForObject(
        "insert into accounts (user_id, type, currency) values (?, 'USER', ?) returning id",
        UUID.class,
        user,
        currency);
  }
}
