package com.sebastianleon.ledger.auth.dto;

import jakarta.validation.constraints.NotBlank;

public record DisableTwoFactorRequest(@NotBlank String password, @NotBlank String code) {

  @Override
  public String toString() {
    return "DisableTwoFactorRequest[password=***]";
  }
}
