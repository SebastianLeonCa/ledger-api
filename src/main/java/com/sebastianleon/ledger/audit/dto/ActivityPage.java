package com.sebastianleon.ledger.audit.dto;

import java.util.List;

/** {@code nextCursor} es null cuando no hay más páginas. */
public record ActivityPage(List<ActivityResponse> items, String nextCursor) {}
