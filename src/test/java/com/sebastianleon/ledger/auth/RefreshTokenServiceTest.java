package com.sebastianleon.ledger.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.sebastianleon.ledger.audit.AuditPublisher;
import com.sebastianleon.ledger.auth.RefreshTokenService.IssuedRefreshToken;
import com.sebastianleon.ledger.common.error.ApiException;
import com.sebastianleon.ledger.common.error.ErrorCode;
import com.sebastianleon.ledger.security.JwtProperties;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
class RefreshTokenServiceTest {

  private static final Instant NOW = Instant.parse("2027-01-15T10:00:00Z");
  private static final UUID USER_ID = UUID.randomUUID();
  private static final UUID FAMILY_ID = UUID.randomUUID();

  @Mock RefreshTokenRepository repository;
  @Mock TokenService tokenService;
  @Mock AuditPublisher audit;

  private RefreshTokenService service;

  @BeforeEach
  void setUp() {
    JwtProperties props =
        new JwtProperties(
            "ledger-api", Duration.ofMinutes(15), Duration.ofDays(7), null, null, true);
    service =
        new RefreshTokenService(
            repository, tokenService, props, audit, Clock.fixed(NOW, ZoneOffset.UTC));
  }

  @Test
  void rotateRevokesCurrentTokenAndIssuesOneInTheSameFamily() {
    RefreshToken current = token(NOW.plus(Duration.ofDays(1)));
    when(tokenService.hashRefreshToken("old")).thenReturn("old-hash");
    when(repository.findByTokenHashForUpdate("old-hash")).thenReturn(Optional.of(current));
    when(tokenService.generateRefreshToken()).thenReturn("new");
    when(tokenService.hashRefreshToken("new")).thenReturn("new-hash");
    UUID newId = UUID.randomUUID();
    when(repository.save(any(RefreshToken.class)))
        .thenAnswer(inv -> {
          RefreshToken saved = inv.getArgument(0);
          ReflectionTestUtils.setField(saved, "id", newId); // lo haría Hibernate al persistir
          return saved;
        });

    IssuedRefreshToken next = service.rotate("old");

    assertThat(next.value()).isEqualTo("new");
    assertThat(next.familyId()).isEqualTo(FAMILY_ID);
    assertThat(next.expiresAt()).isEqualTo(NOW.plus(Duration.ofDays(7)));
    assertThat(current.revokedAt()).isEqualTo(NOW);
    assertThat(current.replacedBy()).isEqualTo(newId);
    verify(repository, never()).revokeFamily(any(), any());
  }

  @Test
  void reusingARotatedTokenRevokesTheWholeFamily() {
    RefreshToken alreadyRotated = token(NOW.plus(Duration.ofDays(1)));
    alreadyRotated.markReplaced(UUID.randomUUID(), NOW.minusSeconds(60));
    when(tokenService.hashRefreshToken("old")).thenReturn("old-hash");
    when(repository.findByTokenHashForUpdate("old-hash")).thenReturn(Optional.of(alreadyRotated));

    assertThatThrownBy(() -> service.rotate("old"))
        .isInstanceOf(ApiException.class)
        .extracting(e -> ((ApiException) e).errorCode())
        .isEqualTo(ErrorCode.INVALID_REFRESH_TOKEN);
    verify(repository).revokeFamily(FAMILY_ID, NOW);
    verify(repository, never()).save(any());
  }

  @Test
  void expiredTokenIsRejectedWithoutIssuingANewOne() {
    when(tokenService.hashRefreshToken("old")).thenReturn("old-hash");
    when(repository.findByTokenHashForUpdate("old-hash")).thenReturn(Optional.of(token(NOW)));

    assertThatThrownBy(() -> service.rotate("old")).isInstanceOf(ApiException.class);
    verify(repository, never()).save(any());
  }

  @Test
  void unknownTokenIsRejected() {
    when(tokenService.hashRefreshToken(anyString())).thenReturn("unknown-hash");
    when(repository.findByTokenHashForUpdate("unknown-hash")).thenReturn(Optional.empty());

    assertThatThrownBy(() -> service.rotate("whatever")).isInstanceOf(ApiException.class);
  }

  @Test
  void logoutRevokesTheFamilyOfTheToken() {
    when(tokenService.hashRefreshToken("tok")).thenReturn("tok-hash");
    when(repository.findByTokenHashForUpdate("tok-hash"))
        .thenReturn(Optional.of(token(NOW.plusSeconds(60))));

    service.revokeFamilyOf("tok");

    verify(repository).revokeFamily(FAMILY_ID, NOW);
  }

  private static RefreshToken token(Instant expiresAt) {
    return new RefreshToken(
        USER_ID, "old-hash", FAMILY_ID, NOW.minus(Duration.ofDays(1)), expiresAt);
  }
}
