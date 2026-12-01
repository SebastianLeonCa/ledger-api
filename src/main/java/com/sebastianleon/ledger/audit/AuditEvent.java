package com.sebastianleon.ledger.audit;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/** Evento de dominio que se publica durante la operación y se guarda solo si esta hace commit. */
public record AuditEvent(
    UUID actorId,
    AuditAction action,
    String resourceId,
    String ip,
    String userAgent,
    Map<String, Object> metadata,
    Instant createdAt) {}
