package com.sebastianleon.ledger.ledger;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Transferencias MAYORES a este monto (en unidades mínimas) exigen X-TOTP-Code. 100000 = 1,000.00.
 */
@ConfigurationProperties("ledger.step-up")
public record StepUpProperties(@DefaultValue("100000") long transferThreshold) {}
