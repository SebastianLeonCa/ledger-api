package com.sebastianleon.ledger.ledger.dto;

import java.util.List;

/** {@code nextCursor} es null cuando no hay más páginas. */
public record TransactionPage(List<TransactionResponse> items, String nextCursor) {}
