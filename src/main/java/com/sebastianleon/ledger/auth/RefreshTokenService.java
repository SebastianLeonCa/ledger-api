package com.sebastianleon.ledger.auth;

import com.sebastianleon.ledger.audit.AuditAction;
import com.sebastianleon.ledger.audit.AuditPublisher;
import com.sebastianleon.ledger.common.error.ApiException;
import com.sebastianleon.ledger.common.error.ErrorCode;
import com.sebastianleon.ledger.security.JwtProperties;
import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Emisión, rotación y revocación de refresh tokens en la base. */
@Service
public class RefreshTokenService {

  private static final Logger log = LoggerFactory.getLogger(RefreshTokenService.class);

  private final RefreshTokenRepository repository;
  private final TokenService tokenService;
  private final JwtProperties props;
  private final AuditPublisher audit;
  private final Clock clock;

  public RefreshTokenService(
      RefreshTokenRepository repository,
      TokenService tokenService,
      JwtProperties props,
      AuditPublisher audit,
      Clock clock) {
    this.repository = repository;
    this.tokenService = tokenService;
    this.props = props;
    this.audit = audit;
    this.clock = clock;
  }

  /** Primer token de una familia nueva (un login). */
  @Transactional
  public IssuedRefreshToken issueNewFamily(UUID userId) {
    return create(userId, UUID.randomUUID(), clock.instant());
  }

  /**
   * Cambia el token por uno nuevo de la misma familia y revoca el anterior. Si el token ya estaba
   * revocado, alguien está reusando un token viejo (posible robo): revocamos toda la familia.
   *
   * <p>{@code noRollbackFor}: la revocación de la familia tiene que guardarse aunque respondamos
   * 401. Sin esto, la excepción haría rollback y deshacería justo la medida de seguridad.
   */
  @Transactional(noRollbackFor = ApiException.class)
  public IssuedRefreshToken rotate(String rawToken) {
    Instant now = clock.instant();
    RefreshToken current =
        repository
            .findByTokenHashForUpdate(tokenService.hashRefreshToken(rawToken))
            .orElseThrow(RefreshTokenService::invalidToken);

    if (current.isRevoked()) {
      repository.revokeFamily(current.familyId(), now);
      log.warn(
          "Refresh token reuse detected: revoked family {} of user {}",
          current.familyId(),
          current.userId());
      audit.publish(
          AuditAction.REFRESH_TOKEN_REUSE_DETECTED,
          current.userId(),
          current.familyId(),
          Map.of("familyId", current.familyId().toString()));
      throw invalidToken();
    }
    if (current.isExpired(now)) {
      throw invalidToken();
    }

    IssuedRefreshToken next = create(current.userId(), current.familyId(), now);
    current.markReplaced(next.id(), now);
    return next;
  }

  /** Logout: revoca la familia del token si existe. Si no existe no hacemos nada (idempotente). */
  @Transactional
  public void revokeFamilyOf(String rawToken) {
    repository
        .findByTokenHashForUpdate(tokenService.hashRefreshToken(rawToken))
        .ifPresent(token -> repository.revokeFamily(token.familyId(), clock.instant()));
  }

  @Transactional
  public void revokeFamily(UUID familyId) {
    repository.revokeFamily(familyId, clock.instant());
  }

  private IssuedRefreshToken create(UUID userId, UUID familyId, Instant now) {
    String raw = tokenService.generateRefreshToken();
    RefreshToken saved =
        repository.save(
            new RefreshToken(
                userId,
                tokenService.hashRefreshToken(raw),
                familyId,
                now,
                now.plus(props.refreshTokenTtl())));
    return new IssuedRefreshToken(raw, saved.id(), userId, familyId, saved.expiresAt());
  }

  private static ApiException invalidToken() {
    return new ApiException(ErrorCode.INVALID_REFRESH_TOKEN, "Refresh token is invalid or expired");
  }

  /** El valor en texto plano solo existe aquí, para devolvérselo una vez al cliente. */
  public record IssuedRefreshToken(
      String value, UUID id, UUID userId, UUID familyId, Instant expiresAt) {}
}
