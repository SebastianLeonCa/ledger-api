package com.sebastianleon.ledger.auth.dto;

import jakarta.validation.constraints.NotBlank;

public record LoginRequest(@NotBlank String email, @NotBlank String password) {

  @Override
  public String toString() {
    return "LoginRequest[email=" + email + ", password=***]"; // nunca loguear la contraseña
  }
}
