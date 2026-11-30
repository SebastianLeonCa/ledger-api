package com.sebastianleon.ledger.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import com.sebastianleon.ledger.auth.TokenService.AccessToken;
import com.sebastianleon.ledger.security.JwtProperties;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

class TokenServiceTest {

  private static final Instant NOW = Instant.parse("2027-01-15T10:00:00Z");
  private static final JwtProperties PROPS =
      new JwtProperties("ledger-api", Duration.ofMinutes(15), Duration.ofDays(7), null, null, true);

  private static RSAKey key;
  private final TokenService tokenService =
      new TokenService(
          new NimbusJwtEncoder(new ImmutableJWKSet<>(new JWKSet(key))),
          PROPS,
          Clock.fixed(NOW, ZoneOffset.UTC));

  @BeforeAll
  static void generateKey() throws Exception {
    key = new RSAKeyGenerator(2048).keyID("test").generate();
  }

  @Test
  void accessTokenHasExpectedClaimsAndExpiresIn15Minutes() throws Exception {
    UUID userId = UUID.randomUUID();

    AccessToken token = tokenService.issueAccessToken(userId);
    Jwt jwt = decoderAt(NOW).decode(token.value());

    assertThat(jwt.getSubject()).isEqualTo(userId.toString());
    assertThat(jwt.getIssuedAt()).isEqualTo(NOW);
    assertThat(jwt.getExpiresAt()).isEqualTo(NOW.plus(Duration.ofMinutes(15)));
    assertThat(token.expiresAt()).isEqualTo(jwt.getExpiresAt());
    assertThat(jwt.getId()).isNotBlank();
    assertThat(jwt.getClaimAsString("iss")).isEqualTo("ledger-api");
    assertThat(jwt.getHeaders()).containsEntry("alg", "RS256");
  }

  @Test
  void eachAccessTokenHasUniqueJti() throws Exception {
    UUID userId = UUID.randomUUID();
    String first = decoderAt(NOW).decode(tokenService.issueAccessToken(userId).value()).getId();
    String second = decoderAt(NOW).decode(tokenService.issueAccessToken(userId).value()).getId();
    assertThat(first).isNotEqualTo(second);
  }

  @Test
  void accessTokenIsRejectedAfterExpiration() throws Exception {
    String token = tokenService.issueAccessToken(UUID.randomUUID()).value();
    NimbusJwtDecoder decoder = decoderAt(NOW.plus(Duration.ofMinutes(16)));

    assertThatThrownBy(() -> decoder.decode(token)).isInstanceOf(JwtException.class);
  }

  @Test
  void accessTokenSignedWithAnotherKeyIsRejected() throws Exception {
    RSAKey otherKey = new RSAKeyGenerator(2048).generate();
    NimbusJwtDecoder decoder = NimbusJwtDecoder.withPublicKey(otherKey.toRSAPublicKey()).build();
    String token = tokenService.issueAccessToken(UUID.randomUUID()).value();

    assertThatThrownBy(() -> decoder.decode(token)).isInstanceOf(JwtException.class);
  }

  @Test
  void refreshTokensAreRandomAndUrlSafe() {
    Set<String> tokens = new HashSet<>();
    for (int i = 0; i < 100; i++) {
      tokens.add(tokenService.generateRefreshToken());
    }
    assertThat(tokens).hasSize(100);
    // 32 bytes en base64url sin padding = 43 caracteres
    assertThat(tokens).allMatch(t -> t.matches("[A-Za-z0-9_-]{43}"));
  }

  @Test
  void refreshTokenHashIsDeterministicSha256Hex() {
    String token = tokenService.generateRefreshToken();

    String hash = tokenService.hashRefreshToken(token);

    assertThat(hash).matches("[0-9a-f]{64}").isEqualTo(tokenService.hashRefreshToken(token));
    assertThat(hash).isNotEqualTo(token);
  }

  private static NimbusJwtDecoder decoderAt(Instant instant) throws Exception {
    NimbusJwtDecoder decoder = NimbusJwtDecoder.withPublicKey(key.toRSAPublicKey()).build();
    JwtTimestampValidator validator = new JwtTimestampValidator(Duration.ZERO);
    validator.setClock(Clock.fixed(instant, ZoneOffset.UTC));
    decoder.setJwtValidator(validator);
    return decoder;
  }
}
