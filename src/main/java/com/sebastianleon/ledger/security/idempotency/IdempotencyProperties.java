package com.sebastianleon.ledger.security.idempotency;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * {@code ttl}: cuánto tiempo se recuerda una respuesta. {@code lease}: cuánto dura la reserva de
 * una key en curso antes de que un reintento pueda tomarla (si el proceso original murió).
 */
@ConfigurationProperties("ledger.idempotency")
public record IdempotencyProperties(
    @DefaultValue("24h") Duration ttl, @DefaultValue("30s") Duration lease) {}
