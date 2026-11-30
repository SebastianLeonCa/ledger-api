package com.sebastianleon.ledger.security.ratelimit;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/** Límites por minuto: por usuario autenticado y por IP en el login (anti fuerza bruta). */
@ConfigurationProperties("ledger.rate-limit")
public record RateLimitProperties(
    @DefaultValue("true") boolean enabled,
    @DefaultValue("100") long userRequestsPerMinute,
    @DefaultValue("10") long loginRequestsPerMinute) {}
