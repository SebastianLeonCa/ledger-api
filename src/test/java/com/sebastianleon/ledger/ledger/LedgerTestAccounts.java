package com.sebastianleon.ledger.ledger;

import com.sebastianleon.ledger.accounts.Account;
import com.sebastianleon.ledger.common.money.Money;
import java.time.Instant;
import java.util.Currency;
import java.util.UUID;
import org.springframework.test.util.ReflectionTestUtils;

/** Crea entidades Account en memoria para tests unitarios (el id lo asignaría Hibernate). */
final class LedgerTestAccounts {

  private LedgerTestAccounts() {}

  static Account userAccount(UUID id, UUID ownerId, String currency, long balance) {
    Account account = Account.openFor(ownerId, Currency.getInstance(currency), Instant.EPOCH);
    ReflectionTestUtils.setField(account, "id", id);
    if (balance != 0) {
      account.applyPosting(Money.of(balance, currency));
    }
    return account;
  }
}
