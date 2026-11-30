package com.sebastianleon.ledger.security;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Configuración del JWT. Las claves vienen en PEM por variable de entorno (JWT_PUBLIC_KEY /
 * JWT_PRIVATE_KEY). Solo en local y test se permite generar un par efímero si no están definidas.
 */
@ConfigurationProperties("ledger.jwt")
public record JwtProperties(
    @DefaultValue("ledger-api") String issuer,
    @DefaultValue("15m") Duration accessTokenTtl,
    @DefaultValue("7d") Duration refreshTokenTtl,
    String publicKey,
    String privateKey,
    @DefaultValue("false") boolean allowEphemeralKeys) {}
