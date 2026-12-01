package com.sebastianleon.ledger.auth;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/**
 * El "mfa_token" del login en dos pasos: opaco, en Redis, 5 minutos, un solo uso y máximo 5
 * intentos. No es un JWT a propósito: si lo fuera, el filtro de JWT podría aceptarlo como access
 * token y saltarse el segundo factor. Y sin límite de intentos, 6 dígitos se adivinan por fuerza
 * bruta.
 */
@Component
public class MfaChallengeStore {

  static final Duration TTL = Duration.ofMinutes(5);
  static final int MAX_ATTEMPTS = 5;
  private static final SecureRandom RANDOM = new SecureRandom();

  private final StringRedisTemplate redis;

  public MfaChallengeStore(StringRedisTemplate redis) {
    this.redis = redis;
  }

  public Challenge create(UUID userId) {
    byte[] bytes = new byte[32];
    RANDOM.nextBytes(bytes);
    String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    String key = key(token);
    redis.opsForHash().putAll(key, Map.of("userId", userId.toString(), "attempts", "0"));
    redis.expire(key, TTL);
    return new Challenge(token, TTL);
  }

  public Optional<UUID> find(String token) {
    Object userId = redis.opsForHash().get(key(token), "userId");
    return Optional.ofNullable(userId).map(id -> UUID.fromString(id.toString()));
  }

  /** Suma un intento fallido; devuelve false si se agotaron (y el token queda invalidado). */
  public boolean recordFailure(String token) {
    String key = key(token);
    Long attempts = redis.opsForHash().increment(key, "attempts", 1);
    if (attempts == null || attempts >= MAX_ATTEMPTS) {
      redis.delete(key);
      return false;
    }
    return true;
  }

  /** Lo borra; true solo para el primero que lo consume (un solo uso). */
  public boolean consume(String token) {
    return Boolean.TRUE.equals(redis.delete(key(token)));
  }

  /** En Redis guardamos el hash del token, no el token. */
  private static String key(String token) {
    try {
      byte[] digest =
          MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8));
      return "mfa:" + HexFormat.of().formatHex(digest);
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }

  public record Challenge(String token, Duration ttl) {}
}
