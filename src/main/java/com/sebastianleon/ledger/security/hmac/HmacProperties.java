package com.sebastianleon.ledger.security.hmac;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.util.unit.DataSize;

/**
 * {@code encryptionKey}: clave AES-256 en Base64 para cifrar los secretos de los api_clients
 * (variable HMAC_SECRET_ENCRYPTION_KEY). {@code maxClockSkew}: diferencia máxima aceptada entre
 * X-Timestamp y el reloj del servidor.
 */
@ConfigurationProperties("ledger.hmac")
public record HmacProperties(
    String encryptionKey,
    @DefaultValue("false") boolean allowEphemeralEncryptionKey,
    @DefaultValue("5m") Duration maxClockSkew,
    @DefaultValue("1MB") DataSize maxBodySize) {

  /**
   * Un timestamp es válido en [T - skew, T + skew], o sea durante 2 × skew. El nonce tiene que
   * recordarse ese tiempo completo; con solo 5 min, un request firmado con T en el futuro podría
   * reenviarse después de que el nonce expire.
   */
  public Duration nonceTtl() {
    return maxClockSkew.multipliedBy(2);
  }
}
