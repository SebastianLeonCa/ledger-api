package com.sebastianleon.ledger.security.hmac;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/** Nonces ya usados, en Redis con TTL. SET NX es atómico: dos requests iguales no pasan ambos. */
@Component
public class NonceStore {

  private final StringRedisTemplate redis;
  private final HmacProperties props;

  public NonceStore(StringRedisTemplate redis, HmacProperties props) {
    this.redis = redis;
    this.props = props;
  }

  /** true si el nonce es nuevo (y queda marcado); false si ya se había usado. */
  public boolean markUsed(String keyId, String nonce) {
    Boolean stored =
        redis.opsForValue().setIfAbsent("hmac:nonce:" + keyId + ":" + nonce, "1", props.nonceTtl());
    return Boolean.TRUE.equals(stored);
  }
}
