package com.sebastianleon.ledger.security.idempotency;

import com.sebastianleon.ledger.common.error.ApiException;
import com.sebastianleon.ledger.common.error.ErrorCode;
import java.util.regex.Pattern;

/**
 * Valor del header {@code Idempotency-Key}, obligatorio en toda operación que mueve dinero. En el
 * sprint 2 solo se exige y valida; en el sprint 3 se usa para no ejecutar dos veces el mismo
 * request.
 */
public record IdempotencyKey(String value) {

  public static final String HEADER = "Idempotency-Key";

  /** 1 a 255 caracteres ASCII visibles (un UUID es lo típico). */
  private static final Pattern VALID = Pattern.compile("[\\x21-\\x7E]{1,255}");

  public static IdempotencyKey require(String raw) {
    if (raw == null || raw.isBlank()) {
      throw new ApiException(
          ErrorCode.IDEMPOTENCY_KEY_REQUIRED, HEADER + " header is required for this operation");
    }
    if (!VALID.matcher(raw).matches()) {
      throw new ApiException(
          ErrorCode.VALIDATION_FAILED, HEADER + " must be 1-255 visible ASCII characters");
    }
    return new IdempotencyKey(raw);
  }
}
