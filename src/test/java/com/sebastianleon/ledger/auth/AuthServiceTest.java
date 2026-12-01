package com.sebastianleon.ledger.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.sebastianleon.ledger.audit.AuditPublisher;
import com.sebastianleon.ledger.auth.dto.LoginRequest;
import com.sebastianleon.ledger.auth.dto.MfaRequiredResponse;
import com.sebastianleon.ledger.auth.dto.RegisterRequest;
import com.sebastianleon.ledger.auth.dto.TokenResponse;
import com.sebastianleon.ledger.common.error.ApiException;
import com.sebastianleon.ledger.common.error.ErrorCode;
import com.sebastianleon.ledger.security.JwtProperties;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;

@ExtendWith(MockitoExtension.class)
class AuthServiceTest {

  private static final Instant NOW = Instant.parse("2027-01-15T10:00:00Z");
  private static final String PASSWORD = "correct horse battery";

  @Mock UserRepository users;
  @Mock RefreshTokenService refreshTokens;
  @Mock TokenService tokenService;
  @Mock PasswordEncoder passwordEncoder;
  @Mock MfaChallengeStore mfaChallenges;
  @Mock AuditPublisher audit;

  private final LoginLockoutPolicy lockoutPolicy =
      new LoginLockoutPolicy(
          new LockoutProperties(
              5, Duration.ofMinutes(15), Duration.ofMinutes(15), Duration.ofHours(24)));
  private AuthService service;

  @BeforeEach
  void setUp() {
    when(passwordEncoder.encode(anyString())).thenReturn("dummy-hash");
    JwtProperties props =
        new JwtProperties(
            "ledger-api", Duration.ofMinutes(15), Duration.ofDays(7), null, null, true);
    service =
        new AuthService(
            users,
            refreshTokens,
            tokenService,
            lockoutPolicy,
            passwordEncoder,
            props,
            mfaChallenges,
            audit,
            Clock.fixed(NOW, ZoneOffset.UTC));
  }

  @Test
  void registerNormalizesEmailToLowercase() {
    when(users.existsByEmail("ana@example.com")).thenReturn(false);
    when(users.saveAndFlush(any(User.class))).thenAnswer(inv -> inv.getArgument(0));

    service.register(new RegisterRequest("  Ana@Example.COM ", PASSWORD));

    ArgumentCaptor<User> saved = ArgumentCaptor.forClass(User.class);
    verify(users).saveAndFlush(saved.capture());
    assertThat(saved.getValue().email()).isEqualTo("ana@example.com");
    assertThat(saved.getValue().passwordHash()).isEqualTo("dummy-hash");
  }

  @Test
  void registerRejectsDuplicateEmail() {
    when(users.existsByEmail("ana@example.com")).thenReturn(true);

    assertErrorCode(
        () -> service.register(new RegisterRequest("ana@example.com", PASSWORD)),
        ErrorCode.EMAIL_ALREADY_REGISTERED);
  }

  @Test
  void registerRejectsPasswordLongerThan72Bytes() {
    String longPassword = "ñ".repeat(40); // 40 caracteres pero 80 bytes en UTF-8

    assertErrorCode(
        () -> service.register(new RegisterRequest("ana@example.com", longPassword)),
        ErrorCode.VALIDATION_FAILED);
  }

  @Test
  void unknownEmailStillRunsBcryptAndReturnsGenericError() {
    when(users.findByEmailForUpdate("nobody@example.com")).thenReturn(Optional.empty());

    assertErrorCode(
        () -> service.login(new LoginRequest("nobody@example.com", PASSWORD)),
        ErrorCode.INVALID_CREDENTIALS);
    verify(passwordEncoder).matches(PASSWORD, "dummy-hash");
  }

  @Test
  void wrongPasswordReturnsSameGenericErrorAndCountsTheFailure() {
    User user = new User("ana@example.com", "real-hash", NOW);
    when(users.findByEmailForUpdate("ana@example.com")).thenReturn(Optional.of(user));
    when(passwordEncoder.matches("wrong password!", "real-hash")).thenReturn(false);

    assertErrorCode(
        () -> service.login(new LoginRequest("ana@example.com", "wrong password!")),
        ErrorCode.INVALID_CREDENTIALS);
    assertThat(user.failedLoginCount()).isEqualTo(1);
  }

  @Test
  void lockedAccountIsRejectedEvenWithCorrectPassword() {
    User user = new User("ana@example.com", "real-hash", NOW);
    for (int i = 0; i < 5; i++) {
      lockoutPolicy.registerFailure(user, NOW.minusSeconds(10 - i));
    }
    when(users.findByEmailForUpdate("ana@example.com")).thenReturn(Optional.of(user));
    when(passwordEncoder.matches(PASSWORD, "real-hash")).thenReturn(true);

    assertErrorCode(
        () -> service.login(new LoginRequest("ana@example.com", PASSWORD)),
        ErrorCode.INVALID_CREDENTIALS);
    verify(refreshTokens, never()).issueNewFamily(any());
  }

  @Test
  void successfulLoginResetsFailuresAndIssuesTokens() {
    User user = new User("ana@example.com", "real-hash", NOW);
    lockoutPolicy.registerFailure(user, NOW.minusSeconds(30));
    when(users.findByEmailForUpdate("ana@example.com")).thenReturn(Optional.of(user));
    when(passwordEncoder.matches(PASSWORD, "real-hash")).thenReturn(true);
    when(tokenService.issueAccessToken(any()))
        .thenReturn(new TokenService.AccessToken("access", NOW.plusSeconds(900)));
    when(refreshTokens.issueNewFamily(any()))
        .thenReturn(new RefreshTokenService.IssuedRefreshToken("refresh", null, null, null, NOW));

    var response = (TokenResponse) service.login(new LoginRequest("ANA@example.com", PASSWORD));

    assertThat(response.accessToken()).isEqualTo("access");
    assertThat(response.refreshToken()).isEqualTo("refresh");
    assertThat(response.expiresIn()).isEqualTo(900);
    assertThat(user.failedLoginCount()).isZero();
    verify(passwordEncoder).matches(eq(PASSWORD), eq("real-hash"));
  }

  @Test
  void userWithTwoFactorGetsAChallengeInsteadOfTokens() {
    User user = new User("ana@example.com", "real-hash", NOW);
    user.startTotpSetup(new byte[] {1});
    user.enableTotp(NOW, 1);
    when(users.findByEmailForUpdate("ana@example.com")).thenReturn(Optional.of(user));
    when(passwordEncoder.matches(PASSWORD, "real-hash")).thenReturn(true);
    when(mfaChallenges.create(any()))
        .thenReturn(new MfaChallengeStore.Challenge("mfa-token", Duration.ofMinutes(5)));

    var response = service.login(new LoginRequest("ana@example.com", PASSWORD));

    assertThat(response).isEqualTo(new MfaRequiredResponse("mfa-token", 300));
    verify(refreshTokens, never()).issueNewFamily(any());
    verify(tokenService, never()).issueAccessToken(any());
  }

  private static void assertErrorCode(ThrowingCallable call, ErrorCode expected) {
    assertThatThrownBy(call)
        .isInstanceOf(ApiException.class)
        .extracting(e -> ((ApiException) e).errorCode())
        .isEqualTo(expected);
  }
}
