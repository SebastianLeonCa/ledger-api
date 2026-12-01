package com.sebastianleon.ledger.auth.dto;

/**
 * Paso 1 del login con 2FA: contraseña correcta, falta el código. {@code expiresIn} en segundos.
 */
public record MfaRequiredResponse(boolean mfaRequired, String mfaToken, long expiresIn)
    implements LoginResponse {

  public MfaRequiredResponse(String mfaToken, long expiresIn) {
    this(true, mfaToken, expiresIn);
  }

  @Override
  public String toString() {
    return "MfaRequiredResponse[mfaToken=***]";
  }
}
