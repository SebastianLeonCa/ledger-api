package com.sebastianleon.ledger.ledger.dto;

import com.sebastianleon.ledger.ledger.TransferService.TransferResult;
import java.time.Instant;
import java.util.UUID;

public record TransferResponse(
    UUID journalEntryId,
    UUID fromAccountId,
    UUID toAccountId,
    long amount,
    String currency,
    long fromBalanceAfter,
    Instant createdAt) {

  public static TransferResponse from(TransferResult r) {
    return new TransferResponse(
        r.journalEntryId(),
        r.fromAccountId(),
        r.toAccountId(),
        r.amount().minorUnits(),
        r.amount().currency().getCurrencyCode(),
        r.fromBalanceAfter().minorUnits(),
        r.createdAt());
  }
}
