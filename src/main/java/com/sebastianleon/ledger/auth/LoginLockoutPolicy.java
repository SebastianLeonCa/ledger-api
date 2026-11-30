package com.sebastianleon.ledger.auth;

import java.time.Duration;
import java.time.Instant;
import org.springframework.stereotype.Component;

/** Lógica pura del bloqueo por intentos fallidos; recibe el instante actual para ser testeable. */
@Component
public class LoginLockoutPolicy {

  // 2^20 * 15 min ya supera cualquier máximo razonable; evita overflow del shift.
  private static final int MAX_EXPONENT = 20;

  private final LockoutProperties props;

  public LoginLockoutPolicy(LockoutProperties props) {
    this.props = props;
  }

  public boolean isLocked(User user, Instant now) {
    return user.lockedUntil() != null && now.isBefore(user.lockedUntil());
  }

  public void registerFailure(User user, Instant now) {
    boolean windowExpired =
        user.failedLoginWindowStart() == null
            || !now.isBefore(user.failedLoginWindowStart().plus(props.window()));
    if (windowExpired) {
      user.startFailureWindow(now);
    } else {
      user.incrementFailedLogins();
    }
    if (user.failedLoginCount() >= props.maxAttempts()) {
      user.lockUntil(now.plus(lockDuration(user.lockoutCount())));
    }
  }

  public void registerSuccess(User user) {
    user.clearLoginFailures();
  }

  /** 15 min, 30 min, 1 h, 2 h... hasta maxDuration. */
  Duration lockDuration(int previousLockouts) {
    long factor = 1L << Math.min(previousLockouts, MAX_EXPONENT);
    Duration duration = props.baseDuration().multipliedBy(factor);
    return duration.compareTo(props.maxDuration()) > 0 ? props.maxDuration() : duration;
  }
}
