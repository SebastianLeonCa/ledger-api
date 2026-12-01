package com.sebastianleon.ledger.auth.dto;

import jakarta.validation.constraints.NotBlank;

public record TotpCodeRequest(@NotBlank String code) {}
