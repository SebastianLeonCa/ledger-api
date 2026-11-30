package com.sebastianleon.ledger.accounts.dto;

import com.sebastianleon.ledger.accounts.Account;
import java.time.Instant;
import java.util.UUID;

/** {@code balance} va en unidades mínimas: 1050 en PEN = S/ 10.50. */
public record AccountResponse(
    UUID id, String currency, long balance, String status, Instant createdAt) {

  public static AccountResponse from(Account account) {
    return new AccountResponse(
        account.id(),
        account.currency().getCurrencyCode(),
        account.balance().minorUnits(),
        account.status().name(),
        account.createdAt());
  }
}
