package com.sebastianleon.ledger.security.hmac.dto;

import com.sebastianleon.ledger.security.hmac.ApiClient;
import java.time.Instant;
import java.util.UUID;

public record ApiClientResponse(
    UUID id, String keyId, String name, String status, Instant createdAt, Instant revokedAt) {

  public static ApiClientResponse from(ApiClient client) {
    return new ApiClientResponse(
        client.id(),
        client.keyId(),
        client.name(),
        client.status().name(),
        client.createdAt(),
        client.revokedAt());
  }
}
