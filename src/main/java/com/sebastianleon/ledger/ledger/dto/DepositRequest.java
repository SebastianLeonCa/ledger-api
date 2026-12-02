package com.sebastianleon.ledger.ledger.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/** {@code amount} en unidades mínimas. */
public record DepositRequest(
    @Schema(description = "Minor units: 10000 = 100.00", example = "10000") @NotNull @Positive
        Long amount,
    @Schema(example = "PEN")
        @NotNull
        @Pattern(regexp = "[A-Z]{3}", message = "must be an ISO 4217 code")
        String currency,
    @Size(max = 255) String description) {}
