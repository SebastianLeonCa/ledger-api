package com.sebastianleon.ledger.auth;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class LoginLockoutPolicyTest {

  private static final Instant T0 = Instant.parse("2027-01-15T10:00:00Z");

  private final LoginLockoutPolicy policy =
      new LoginLockoutPolicy(
          new LockoutProperties(
              5, Duration.ofMinutes(15), Duration.ofMinutes(15), Duration.ofHours(24)));

  private final User user = new User("ana@example.com", "hash", T0);

  @Test
  void fourFailuresDoNotLock() {
    failTimes(4, T0);
    assertThat(policy.isLocked(user, T0)).isFalse();
    assertThat(user.failedLoginCount()).isEqualTo(4);
  }

  @Test
  void fifthFailureWithinWindowLocksFor15Minutes() {
    Instant fifth = failTimes(5, T0);

    assertThat(policy.isLocked(user, fifth)).isTrue();
    assertThat(user.lockedUntil()).isEqualTo(fifth.plus(Duration.ofMinutes(15)));
    assertThat(policy.isLocked(user, fifth.plus(Duration.ofMinutes(15)))).isFalse();
  }

  @Test
  void failuresSpreadBeyondTheWindowDoNotLock() {
    failTimes(4, T0);
    policy.registerFailure(user, T0.plus(Duration.ofMinutes(15))); // la ventana ya venció

    assertThat(policy.isLocked(user, T0.plus(Duration.ofMinutes(15)))).isFalse();
    assertThat(user.failedLoginCount()).isEqualTo(1);
  }

  @Test
  void consecutiveLockoutsDoubleTheDuration() {
    failTimes(5, T0);
    Instant fifthAfterUnlock = failTimes(5, user.lockedUntil());

    assertThat(user.lockedUntil()).isEqualTo(fifthAfterUnlock.plus(Duration.ofMinutes(30)));
    assertThat(user.lockoutCount()).isEqualTo(2);
  }

  @Test
  void lockDurationIsCappedAtMaximum() {
    assertThat(policy.lockDuration(0)).isEqualTo(Duration.ofMinutes(15));
    assertThat(policy.lockDuration(3)).isEqualTo(Duration.ofHours(2));
    assertThat(policy.lockDuration(10)).isEqualTo(Duration.ofHours(24));
    assertThat(policy.lockDuration(1_000)).isEqualTo(Duration.ofHours(24));
  }

  @Test
  void successfulLoginResetsEverything() {
    failTimes(5, T0);
    policy.registerSuccess(user);

    assertThat(user.failedLoginCount()).isZero();
    assertThat(user.lockoutCount()).isZero();
    assertThat(user.lockedUntil()).isNull();
    assertThat(user.failedLoginWindowStart()).isNull();
  }

  /** Registra {@code times} fallos separados por 1 s y devuelve el instante del último. */
  private Instant failTimes(int times, Instant start) {
    Instant at = start;
    for (int i = 0; i < times; i++) {
      at = start.plusSeconds(i);
      policy.registerFailure(user, at);
    }
    return at;
  }
}
