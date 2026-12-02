package com.sebastianleon.ledger.auth;

import com.sebastianleon.ledger.audit.AuditAction;
import com.sebastianleon.ledger.audit.AuditPublisher;
import com.sebastianleon.ledger.auth.dto.RecoveryCodesResponse;
import com.sebastianleon.ledger.auth.dto.TokenResponse;
import com.sebastianleon.ledger.auth.dto.TwoFactorSetupResponse;
import com.sebastianleon.ledger.common.error.ApiException;
import com.sebastianleon.ledger.common.error.ErrorCode;
import com.sebastianleon.ledger.demo.DemoProperties;
import com.sebastianleon.ledger.security.hmac.SecretCipher;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;
import java.util.UUID;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 2FA con TOTP: alta en dos pasos (setup → enable), segundo paso del login, step-up para
 * transferencias grandes y baja. Toda verificación de código bloquea la fila del usuario (FOR
 * UPDATE) para que el anti-reuso no tenga carreras.
 */
@Service
public class TwoFactorService {

  private final UserRepository users;
  private final RecoveryCodeRepository recoveryCodes;
  private final TotpService totp;
  private final SecretCipher cipher;
  private final MfaChallengeStore challenges;
  private final AuthService authService;
  private final PasswordEncoder passwordEncoder;
  private final AuditPublisher audit;
  private final DemoProperties demo;
  private final Clock clock;

  public TwoFactorService(
      UserRepository users,
      RecoveryCodeRepository recoveryCodes,
      TotpService totp,
      SecretCipher cipher,
      MfaChallengeStore challenges,
      AuthService authService,
      PasswordEncoder passwordEncoder,
      AuditPublisher audit,
      DemoProperties demo,
      Clock clock) {
    this.users = users;
    this.recoveryCodes = recoveryCodes;
    this.totp = totp;
    this.cipher = cipher;
    this.challenges = challenges;
    this.authService = authService;
    this.passwordEncoder = passwordEncoder;
    this.audit = audit;
    this.demo = demo;
    this.clock = clock;
  }

  /**
   * Genera un secreto pendiente (cifrado). Hasta confirmar con un código, el 2FA no está activo.
   */
  @Transactional
  public TwoFactorSetupResponse setup(UUID userId) {
    User user = lockUser(userId);
    rejectDemoAccount(user);
    if (user.twoFactorEnabled()) {
      throw new ApiException(ErrorCode.TWO_FACTOR_ALREADY_ENABLED, "Two-factor is already enabled");
    }
    String secret = totp.newSecret();
    user.startTotpSetup(encrypt(userId, secret));
    return new TwoFactorSetupResponse(
        secret, totp.otpauthUri(user.email(), secret), totp.qrCodeDataUri(user.email(), secret));
  }

  /** Confirma el secreto pendiente con un código y devuelve los 10 recovery codes. */
  @Transactional
  public RecoveryCodesResponse enable(UUID userId, String code) {
    User user = lockUser(userId);
    rejectDemoAccount(user);
    if (user.twoFactorEnabled()) {
      throw new ApiException(ErrorCode.TWO_FACTOR_ALREADY_ENABLED, "Two-factor is already enabled");
    }
    if (user.totpPendingSecretCiphertext() == null) {
      throw new ApiException(ErrorCode.TWO_FACTOR_SETUP_REQUIRED, "Call /2fa/setup first");
    }
    String secret = decrypt(userId, user.totpPendingSecretCiphertext());
    OptionalLong step = totp.matchingStep(secret, code, null);
    if (step.isEmpty()) {
      throw new ApiException(ErrorCode.INVALID_TOTP_CODE, "Invalid code");
    }
    Instant now = now();
    user.enableTotp(now, step.getAsLong());
    List<String> codes = replaceRecoveryCodes(userId, now);
    audit.publish(AuditAction.TWO_FACTOR_ENABLED, userId, userId);
    return new RecoveryCodesResponse(codes);
  }

  /**
   * Paso 2 del login. {@code noRollbackFor}: los intentos fallidos deben quedar auditados aunque
   * respondamos 401.
   */
  @Transactional(noRollbackFor = ApiException.class)
  public TokenResponse verifyLogin(String mfaToken, String code, String recoveryCode) {
    if ((code == null) == (recoveryCode == null)) {
      throw new ApiException(
          ErrorCode.VALIDATION_FAILED, "Send exactly one of code or recoveryCode");
    }
    UUID userId = challenges.find(mfaToken).orElseThrow(TwoFactorService::challengeExpired);
    User user = lockUser(userId);
    // Ya con la fila bloqueada: si otro request consumió el token mientras esperábamos, fallamos.
    if (challenges.find(mfaToken).isEmpty() || !user.twoFactorEnabled()) {
      throw challengeExpired();
    }

    boolean valid =
        code != null ? consumeTotp(user, code) : consumeRecoveryCode(user, recoveryCode);
    if (!valid) {
      boolean canRetry = challenges.recordFailure(mfaToken);
      audit.publish(
          AuditAction.MFA_VERIFICATION_FAILED,
          userId,
          userId,
          Map.of("method", code != null ? "totp" : "recovery_code"));
      throw new ApiException(
          ErrorCode.MFA_VERIFICATION_FAILED,
          canRetry ? "Invalid code" : "Too many invalid codes, log in again");
    }
    if (!challenges.consume(mfaToken)) {
      throw challengeExpired();
    }
    if (recoveryCode != null) {
      audit.publish(AuditAction.RECOVERY_CODE_USED, userId, userId);
    }
    audit.publish(
        AuditAction.LOGIN_SUCCEEDED,
        userId,
        userId,
        Map.of("mfa", true, "method", code != null ? "totp" : "recovery_code"));
    return authService.issueSession(userId);
  }

  /**
   * Step-up para operaciones de riesgo: exige 2FA activo y un código TOTP no usado. Los recovery
   * codes no sirven aquí: son para recuperar el acceso, no para autorizar pagos.
   */
  @Transactional
  public void verifyStepUp(UUID userId, String code, String context) {
    User user = lockUser(userId);
    if (!user.twoFactorEnabled()) {
      throw stepUpRequired("Enable two-factor authentication to " + context);
    }
    if (code == null || code.isBlank()) {
      throw stepUpRequired("X-TOTP-Code header is required to " + context);
    }
    if (!consumeTotp(user, code)) {
      throw stepUpRequired("Invalid or already used X-TOTP-Code");
    }
  }

  /** Pide contraseña y código: con solo la sesión, un atacante podría quitar el 2FA. */
  @Transactional
  public void disable(UUID userId, String password, String code) {
    User user = lockUser(userId);
    rejectDemoAccount(user);
    if (!user.twoFactorEnabled()) {
      throw new ApiException(ErrorCode.TWO_FACTOR_NOT_ENABLED, "Two-factor is not enabled");
    }
    boolean passwordOk = passwordEncoder.matches(password, user.passwordHash());
    boolean codeOk = consumeTotp(user, code);
    if (!passwordOk || !codeOk) {
      // No decimos cuál de los dos falló. El rollback deshace el intervalo marcado como usado.
      throw new ApiException(ErrorCode.REAUTHENTICATION_FAILED, "Invalid password or code");
    }
    user.disableTotp();
    recoveryCodes.deleteAllForUser(userId);
    audit.publish(AuditAction.TWO_FACTOR_DISABLED, userId, userId);
  }

  private boolean consumeTotp(User user, String code) {
    String secret = decrypt(user.id(), user.totpSecretCiphertext());
    OptionalLong step = totp.matchingStep(secret, code, user.totpLastUsedStep());
    step.ifPresent(user::markTotpStepUsed);
    return step.isPresent();
  }

  private boolean consumeRecoveryCode(User user, String code) {
    return recoveryCodes
        .findByUserIdAndCodeHashAndUsedAtIsNull(user.id(), RecoveryCodes.hash(code))
        .map(c -> {
          c.markUsed(now());
          return true;
        })
        .orElse(false);
  }

  private List<String> replaceRecoveryCodes(UUID userId, Instant now) {
    recoveryCodes.deleteAllForUser(userId);
    List<String> codes = RecoveryCodes.generate();
    recoveryCodes.saveAll(
        codes.stream().map(c -> new RecoveryCode(userId, RecoveryCodes.hash(c), now)).toList());
    return codes;
  }

  /**
   * La cuenta demo es compartida (sus credenciales son públicas): si un visitante le activara 2FA,
   * nadie más podría entrar.
   */
  private void rejectDemoAccount(User user) {
    if (demo.isDemoAccount(user.email())) {
      throw new ApiException(
          ErrorCode.FORBIDDEN, "The shared demo account cannot change two-factor settings");
    }
  }

  private User lockUser(UUID userId) {
    return users
        .findByIdForUpdate(userId)
        .orElseThrow(() -> new ApiException(ErrorCode.RESOURCE_NOT_FOUND, "User not found"));
  }

  /** El AAD ata el ciphertext a este usuario: copiarlo a otra fila no sirve. */
  private byte[] encrypt(UUID userId, String secret) {
    return cipher.encrypt(secret.getBytes(StandardCharsets.UTF_8), aad(userId));
  }

  private String decrypt(UUID userId, byte[] ciphertext) {
    return new String(cipher.decrypt(ciphertext, aad(userId)), StandardCharsets.UTF_8);
  }

  private static String aad(UUID userId) {
    return "totp:" + userId;
  }

  private Instant now() {
    return clock.instant().truncatedTo(ChronoUnit.MICROS);
  }

  private static ApiException challengeExpired() {
    return new ApiException(
        ErrorCode.MFA_VERIFICATION_FAILED, "Two-factor challenge expired, log in again");
  }

  private static ApiException stepUpRequired(String detail) {
    return new ApiException(ErrorCode.STEP_UP_REQUIRED, detail);
  }
}
