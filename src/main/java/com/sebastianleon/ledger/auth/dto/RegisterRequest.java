package com.sebastianleon.ledger.auth.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record RegisterRequest(
    @Schema(example = "ana@example.com") @NotBlank @Email @Size(max = 254) String email,
    @Schema(example = "correct horse battery") @NotNull @Size(min = 12, max = 72) String password) {

  @Override
  public String toString() {
    return "RegisterRequest[email=" + email + ", password=***]"; // nunca loguear la contraseña
  }
}
