package com.sebastianleon.ledger.audit.dto;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

public record ActivityResponse(
    UUID id,
    String action,
    String resourceId,
    String ip,
    String userAgent,
    Map<String, Object> metadata,
    Instant createdAt) {}
