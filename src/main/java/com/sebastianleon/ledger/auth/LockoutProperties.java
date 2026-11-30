package com.sebastianleon.ledger.auth;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Bloqueo temporal por intentos fallidos: {@code maxAttempts} fallos dentro de {@code window}
 * bloquean la cuenta {@code baseDuration}, duplicándose en cada bloqueo seguido hasta {@code
 * maxDuration}.
 */
@ConfigurationProperties("ledger.auth.lockout")
public record LockoutProperties(
    @DefaultValue("5") int maxAttempts,
    @DefaultValue("15m") Duration window,
    @DefaultValue("15m") Duration baseDuration,
    @DefaultValue("24h") Duration maxDuration) {}
