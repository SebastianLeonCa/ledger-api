package com.sebastianleon.ledger.security.hmac.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CreateApiClientRequest(@NotBlank @Size(max = 100) String name) {}
