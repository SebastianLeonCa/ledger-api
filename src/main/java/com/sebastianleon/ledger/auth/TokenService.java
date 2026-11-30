package com.sebastianleon.ledger.auth;

import com.sebastianleon.ledger.security.JwtProperties;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.UUID;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;

/** Emite access tokens (JWT RS256) y genera/hashea refresh tokens opacos. No toca la base. */
@Service
public class TokenService {

  private static final int REFRESH_TOKEN_BYTES = 32; // 256 bits de entropía
  private static final SecureRandom RANDOM = new SecureRandom();

  private final JwtEncoder jwtEncoder;
  private final JwtProperties props;
  private final Clock clock;

  public TokenService(JwtEncoder jwtEncoder, JwtProperties props, Clock clock) {
    this.jwtEncoder = jwtEncoder;
    this.props = props;
    this.clock = clock;
  }

  public AccessToken issueAccessToken(UUID userId) {
    Instant now = clock.instant();
    Instant expiresAt = now.plus(props.accessTokenTtl());
    JwtClaimsSet claims =
        JwtClaimsSet.builder()
            .issuer(props.issuer())
            .subject(userId.toString())
            .issuedAt(now)
            .expiresAt(expiresAt)
            .id(UUID.randomUUID().toString()) // jti: identifica el token (útil para auditoría)
            .build();
    JwsHeader header = JwsHeader.with(SignatureAlgorithm.RS256).build();
    String value = jwtEncoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
    return new AccessToken(value, expiresAt);
  }

  /** Token opaco aleatorio; el cliente lo guarda y nosotros solo guardamos su hash. */
  public String generateRefreshToken() {
    byte[] bytes = new byte[REFRESH_TOKEN_BYTES];
    RANDOM.nextBytes(bytes);
    return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
  }

  /**
   * SHA-256 basta (no hace falta BCrypt): el token ya tiene 256 bits aleatorios, así que no se
   * puede adivinar por fuerza bruta, y el hash rápido permite buscarlo por índice.
   */
  public String hashRefreshToken(String token) {
    try {
      byte[] digest =
          MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8));
      return HexFormat.of().formatHex(digest);
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException("SHA-256 not available", e);
    }
  }

  public record AccessToken(String value, Instant expiresAt) {}
}
