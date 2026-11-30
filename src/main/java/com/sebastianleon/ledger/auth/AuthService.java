package com.sebastianleon.ledger.auth;

import com.sebastianleon.ledger.auth.RefreshTokenService.IssuedRefreshToken;
import com.sebastianleon.ledger.auth.TokenService.AccessToken;
import com.sebastianleon.ledger.auth.dto.LoginRequest;
import com.sebastianleon.ledger.auth.dto.RegisterRequest;
import com.sebastianleon.ledger.auth.dto.TokenResponse;
import com.sebastianleon.ledger.auth.dto.UserResponse;
import com.sebastianleon.ledger.common.error.ApiException;
import com.sebastianleon.ledger.common.error.ErrorCode;
import com.sebastianleon.ledger.security.JwtProperties;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuthService {

  private static final Logger log = LoggerFactory.getLogger(AuthService.class);

  /** BCrypt solo usa los primeros 72 bytes; más que eso se ignoraría en silencio. */
  static final int BCRYPT_MAX_BYTES = 72;

  private final UserRepository users;
  private final RefreshTokenService refreshTokens;
  private final TokenService tokenService;
  private final LoginLockoutPolicy lockoutPolicy;
  private final PasswordEncoder passwordEncoder;
  private final JwtProperties jwtProps;
  private final Clock clock;

  /**
   * Hash contra el que comparamos cuando el email no existe, para que esa respuesta tarde lo mismo
   * que una contraseña incorrecta y no revele qué emails están registrados.
   */
  private final String dummyHash;

  public AuthService(
      UserRepository users,
      RefreshTokenService refreshTokens,
      TokenService tokenService,
      LoginLockoutPolicy lockoutPolicy,
      PasswordEncoder passwordEncoder,
      JwtProperties jwtProps,
      Clock clock) {
    this.users = users;
    this.refreshTokens = refreshTokens;
    this.tokenService = tokenService;
    this.lockoutPolicy = lockoutPolicy;
    this.passwordEncoder = passwordEncoder;
    this.jwtProps = jwtProps;
    this.clock = clock;
    this.dummyHash = passwordEncoder.encode(UUID.randomUUID().toString());
  }

  @Transactional
  public UserResponse register(RegisterRequest request) {
    String email = normalizeEmail(request.email());
    if (exceedsBcryptLimit(request.password())) {
      throw new ApiException(
          ErrorCode.VALIDATION_FAILED, "Password must be at most 72 bytes in UTF-8");
    }
    if (users.existsByEmail(email)) {
      throw emailAlreadyRegistered();
    }
    try {
      User user =
          users.saveAndFlush(
              new User(email, passwordEncoder.encode(request.password()), clock.instant()));
      return UserResponse.from(user);
    } catch (DataIntegrityViolationException e) {
      // Dos registros simultáneos con el mismo email: el UNIQUE de la base decide.
      throw emailAlreadyRegistered();
    }
  }

  /**
   * {@code noRollbackFor}: el contador de intentos fallidos tiene que guardarse aunque respondamos
   * 401.
   */
  @Transactional(noRollbackFor = ApiException.class)
  public TokenResponse login(LoginRequest request) {
    if (exceedsBcryptLimit(request.password())) {
      throw invalidCredentials();
    }
    Instant now = clock.instant();
    Optional<User> found = users.findByEmailForUpdate(normalizeEmail(request.email()));
    if (found.isEmpty()) {
      passwordEncoder.matches(request.password(), dummyHash);
      throw invalidCredentials();
    }

    User user = found.get();
    // Calculamos el hash siempre, incluso si está bloqueado, para que el tiempo no revele nada.
    boolean passwordMatches = passwordEncoder.matches(request.password(), user.passwordHash());
    if (user.status() != UserStatus.ACTIVE || lockoutPolicy.isLocked(user, now)) {
      // Mismo error genérico: decir "cuenta bloqueada" confirmaría que el email existe.
      throw invalidCredentials();
    }
    if (!passwordMatches) {
      lockoutPolicy.registerFailure(user, now);
      if (lockoutPolicy.isLocked(user, now)) {
        log.info("User {} temporarily locked until {}", user.id(), user.lockedUntil());
      }
      throw invalidCredentials();
    }

    lockoutPolicy.registerSuccess(user);
    return tokens(
        tokenService.issueAccessToken(user.id()), refreshTokens.issueNewFamily(user.id()));
  }

  @Transactional(noRollbackFor = ApiException.class)
  public TokenResponse refresh(String rawRefreshToken) {
    IssuedRefreshToken next = refreshTokens.rotate(rawRefreshToken);
    boolean active =
        users.findById(next.userId()).map(u -> u.status() == UserStatus.ACTIVE).orElse(false);
    if (!active) {
      refreshTokens.revokeFamily(next.familyId());
      throw new ApiException(
          ErrorCode.INVALID_REFRESH_TOKEN, "Refresh token is invalid or expired");
    }
    return tokens(tokenService.issueAccessToken(next.userId()), next);
  }

  @Transactional
  public void logout(String rawRefreshToken) {
    refreshTokens.revokeFamilyOf(rawRefreshToken);
  }

  @Transactional(readOnly = true)
  public UserResponse me(UUID userId) {
    return users
        .findById(userId)
        .map(UserResponse::from)
        .orElseThrow(() -> new ApiException(ErrorCode.RESOURCE_NOT_FOUND, "User not found"));
  }

  private TokenResponse tokens(AccessToken access, IssuedRefreshToken refresh) {
    return new TokenResponse(
        access.value(),
        "Bearer",
        jwtProps.accessTokenTtl().toSeconds(),
        refresh.value(),
        jwtProps.refreshTokenTtl().toSeconds());
  }

  static String normalizeEmail(String email) {
    return email.trim().toLowerCase(Locale.ROOT);
  }

  private static boolean exceedsBcryptLimit(String password) {
    return password.getBytes(StandardCharsets.UTF_8).length > BCRYPT_MAX_BYTES;
  }

  private static ApiException invalidCredentials() {
    return new ApiException(ErrorCode.INVALID_CREDENTIALS, "Invalid email or password");
  }

  private static ApiException emailAlreadyRegistered() {
    return new ApiException(ErrorCode.EMAIL_ALREADY_REGISTERED, "Email is already registered");
  }
}
