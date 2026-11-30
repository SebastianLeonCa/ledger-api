package com.sebastianleon.ledger.ledger.dto;

import com.sebastianleon.ledger.ledger.DepositService.DepositResult;
import java.time.Instant;
import java.util.UUID;

public record DepositResponse(
    UUID journalEntryId,
    UUID accountId,
    long amount,
    String currency,
    long balanceAfter,
    Instant createdAt) {

  public static DepositResponse from(DepositResult r) {
    return new DepositResponse(
        r.journalEntryId(),
        r.accountId(),
        r.amount().minorUnits(),
        r.amount().currency().getCurrencyCode(),
        r.balanceAfter().minorUnits(),
        r.createdAt());
  }
}
