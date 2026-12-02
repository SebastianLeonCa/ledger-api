package com.sebastianleon.ledger.auth.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;

public record LoginRequest(
    @Schema(example = "demo@ledger-api.dev") @NotBlank String email,
    @Schema(example = "demo-password-2027") @NotBlank String password) {

  @Override
  public String toString() {
    return "LoginRequest[email=" + email + ", password=***]"; // nunca loguear la contraseña
  }
}
