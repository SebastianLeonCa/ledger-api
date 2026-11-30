package com.sebastianleon.ledger.auth.dto;

import jakarta.validation.constraints.NotBlank;

/** Body de /auth/refresh y /auth/logout. */
public record RefreshTokenRequest(@NotBlank String refreshToken) {

  @Override
  public String toString() {
    return "RefreshTokenRequest[refreshToken=***]";
  }
}
