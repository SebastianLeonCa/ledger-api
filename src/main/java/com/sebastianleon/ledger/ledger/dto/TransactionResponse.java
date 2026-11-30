package com.sebastianleon.ledger.ledger.dto;

import java.time.Instant;
import java.util.UUID;

/** Un posting de la cuenta: {@code amount} positivo = entra dinero, negativo = sale. */
public record TransactionResponse(
    UUID postingId,
    UUID journalEntryId,
    String type,
    long amount,
    String currency,
    String description,
    Instant createdAt) {}
