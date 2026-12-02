package com.sebastianleon.ledger.ledger.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.util.UUID;

/** {@code amount} en unidades mínimas (convención de Stripe): 1050 PEN = S/ 10.50. */
public record TransferRequest(
    @NotNull UUID fromAccountId,
    @NotNull UUID toAccountId,
    @Schema(description = "Minor units: 2500 = 25.00", example = "2500") @NotNull @Positive
        Long amount,
    @Schema(example = "PEN")
        @NotNull
        @Pattern(regexp = "[A-Z]{3}", message = "must be an ISO 4217 code")
        String currency,
    @Schema(example = "Dinner") @Size(max = 255) String description) {}
