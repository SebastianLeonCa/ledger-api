package com.sebastianleon.ledger.auth.dto;

import jakarta.validation.constraints.NotBlank;

/** Paso 2 del login: el mfaToken más un código TOTP o un recovery code (uno de los dos). */
public record VerifyMfaRequest(@NotBlank String mfaToken, String code, String recoveryCode) {

  @Override
  public String toString() {
    return "VerifyMfaRequest[mfaToken=***]";
  }
}
