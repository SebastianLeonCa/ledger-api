package com.sebastianleon.ledger.ledger.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/** {@code amount} en unidades mínimas. */
public record DepositRequest(
    @NotNull @Positive Long amount,
    @NotNull @Pattern(regexp = "[A-Z]{3}", message = "must be an ISO 4217 code") String currency,
    @Size(max = 255) String description) {}
