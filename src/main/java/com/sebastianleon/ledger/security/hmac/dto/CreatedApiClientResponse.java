package com.sebastianleon.ledger.security.hmac.dto;

import java.time.Instant;
import java.util.UUID;

/** Única respuesta que incluye el secreto: el cliente debe guardarlo, no se vuelve a mostrar. */
public record CreatedApiClientResponse(
    UUID id, String keyId, String secret, String name, Instant createdAt) {

  @Override
  public String toString() {
    return "CreatedApiClientResponse[id=" + id + ", keyId=" + keyId + ", secret=***]";
  }
}
