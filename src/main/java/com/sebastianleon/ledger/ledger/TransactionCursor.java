package com.sebastianleon.ledger.ledger;

import com.sebastianleon.ledger.common.error.ApiException;
import com.sebastianleon.ledger.common.error.ErrorCode;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;

/**
 * Posición en el historial: el (created_at, id) del último elemento devuelto. Se manda al cliente
 * en Base64 para que lo trate como opaco y no dependa de su formato.
 */
record TransactionCursor(Instant createdAt, UUID postingId) {

  String encode() {
    String raw = createdAt + "|" + postingId;
    return Base64.getUrlEncoder()
        .withoutPadding()
        .encodeToString(raw.getBytes(StandardCharsets.UTF_8));
  }

  static TransactionCursor decode(String encoded) {
    try {
      String raw = new String(Base64.getUrlDecoder().decode(encoded), StandardCharsets.UTF_8);
      String[] parts = raw.split("\\|", -1);
      if (parts.length != 2) {
        throw new IllegalArgumentException("Expected two parts");
      }
      return new TransactionCursor(Instant.parse(parts[0]), UUID.fromString(parts[1]));
    } catch (RuntimeException e) {
      throw new ApiException(ErrorCode.INVALID_CURSOR, "Cursor is invalid");
    }
  }
}
