package com.sebastianleon.ledger.security.ratelimit;

import io.github.bucket4j.distributed.ExpirationAfterWriteStrategy;
import io.github.bucket4j.distributed.proxy.ProxyManager;
import io.github.bucket4j.redis.lettuce.Bucket4jLettuce;
import io.lettuce.core.RedisClient;
import io.lettuce.core.RedisURI;
import io.lettuce.core.api.StatefulRedisConnection;
import io.lettuce.core.codec.ByteArrayCodec;
import io.lettuce.core.codec.RedisCodec;
import io.lettuce.core.codec.StringCodec;
import java.time.Duration;
import org.springframework.boot.autoconfigure.data.redis.RedisConnectionDetails;
import org.springframework.boot.autoconfigure.data.redis.RedisProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.util.StringUtils;

/**
 * Las cubetas viven en Redis (no en memoria) para que el límite sea el mismo aunque el API corra en
 * varias instancias. Bucket4j actualiza cada cubeta con compare-and-swap en Redis.
 */
@Configuration
class RateLimitConfig {

  /**
   * Cliente Lettuce propio para Bucket4j, con los mismos datos de conexión que usa Spring Data
   * Redis (en tests, los del contenedor de Testcontainers).
   */
  @Bean(destroyMethod = "shutdown")
  RedisClient rateLimitRedisClient(RedisConnectionDetails details, RedisProperties properties) {
    RedisConnectionDetails.Standalone standalone = details.getStandalone();
    RedisURI.Builder uri =
        RedisURI.builder()
            .withHost(standalone.getHost())
            .withPort(standalone.getPort())
            .withDatabase(standalone.getDatabase())
            .withSsl(properties.getSsl().isEnabled());
    if (StringUtils.hasText(details.getPassword())) {
      if (StringUtils.hasText(details.getUsername())) {
        uri.withAuthentication(details.getUsername(), details.getPassword());
      } else {
        uri.withPassword(details.getPassword().toCharArray());
      }
    }
    return RedisClient.create(uri.build());
  }

  @Bean(destroyMethod = "close")
  StatefulRedisConnection<String, byte[]> rateLimitRedisConnection(RedisClient client) {
    return client.connect(RedisCodec.of(StringCodec.UTF8, ByteArrayCodec.INSTANCE));
  }

  @Bean
  ProxyManager<String> rateLimitBuckets(StatefulRedisConnection<String, byte[]> connection) {
    return Bucket4jLettuce.casBasedBuilder(connection)
        // La clave se borra sola cuando la cubeta estaría llena de nuevo: no acumula basura.
        .expirationAfterWrite(
            ExpirationAfterWriteStrategy.basedOnTimeForRefillingBucketUpToMax(
                Duration.ofMinutes(1)))
        .build();
  }
}
