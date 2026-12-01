package com.sebastianleon.ledger.security.ratelimit;

import com.sebastianleon.ledger.common.error.ErrorCode;
import com.sebastianleon.ledger.security.ProblemSecurityHandler;
import io.github.bucket4j.BucketConfiguration;
import io.github.bucket4j.ConsumptionProbe;
import io.github.bucket4j.distributed.proxy.ProxyManager;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Token bucket por usuario (100/min) y por IP en el login (10/min). Va después de los filtros de
 * autenticación para saber quién es el usuario.
 *
 * <p>Si Redis no responde, dejamos pasar (fail open): preferimos perder el límite un rato a tumbar
 * el API entero. Con los nonces HMAC hacemos lo contrario porque ahí está en juego la seguridad.
 */
public class RateLimitFilter extends OncePerRequestFilter {

  static final String LIMIT_HEADER = "X-RateLimit-Limit";
  static final String REMAINING_HEADER = "X-RateLimit-Remaining";
  static final String RETRY_AFTER_HEADER = "Retry-After";
  static final String LOGIN_PATH = "/api/v1/auth/login";
  static final String MFA_VERIFY_PATH = "/api/v1/auth/2fa/verify";

  private static final Logger log = LoggerFactory.getLogger(RateLimitFilter.class);

  private final ProxyManager<String> buckets;
  private final RateLimitProperties props;
  private final ProblemSecurityHandler problems;

  public RateLimitFilter(
      ProxyManager<String> buckets, RateLimitProperties props, ProblemSecurityHandler problems) {
    this.buckets = buckets;
    this.props = props;
    this.problems = problems;
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    Limit limit = props.enabled() ? limitFor(request) : null;
    if (limit == null) {
      chain.doFilter(request, response);
      return;
    }

    ConsumptionProbe probe;
    try {
      probe =
          buckets
              .getProxy(limit.key(), () -> perMinute(limit.requestsPerMinute()))
              .tryConsumeAndReturnRemaining(1);
    } catch (RuntimeException e) {
      log.warn("Rate limiter unavailable, allowing request: {}", e.toString());
      chain.doFilter(request, response);
      return;
    }

    response.setHeader(LIMIT_HEADER, String.valueOf(limit.requestsPerMinute()));
    response.setHeader(REMAINING_HEADER, String.valueOf(probe.getRemainingTokens()));
    if (probe.isConsumed()) {
      chain.doFilter(request, response);
      return;
    }
    long retryAfterSeconds =
        Math.max(1, Duration.ofNanos(probe.getNanosToWaitForRefill()).toSeconds() + 1);
    response.setHeader(RETRY_AFTER_HEADER, String.valueOf(retryAfterSeconds));
    problems.write(
        response,
        ErrorCode.RATE_LIMITED,
        "Rate limit exceeded, retry in " + retryAfterSeconds + "s");
  }

  private Limit limitFor(HttpServletRequest request) {
    if ("POST".equals(request.getMethod()) && LOGIN_PATH.equals(request.getRequestURI())) {
      // getRemoteAddr: detrás de un proxy habrá que confiar en X-Forwarded-For (sprint 6).
      return new Limit("rl:login:ip:" + request.getRemoteAddr(), props.loginRequestsPerMinute());
    }
    if ("POST".equals(request.getMethod()) && MFA_VERIFY_PATH.equals(request.getRequestURI())) {
      // Además del límite de 5 intentos por mfa_token: frena a quien pida muchos desafíos.
      return new Limit("rl:mfa:ip:" + request.getRemoteAddr(), props.loginRequestsPerMinute());
    }
    Authentication auth = SecurityContextHolder.getContext().getAuthentication();
    if (auth != null && auth.isAuthenticated() && !(auth instanceof AnonymousAuthenticationToken)) {
      return new Limit("rl:user:" + auth.getName(), props.userRequestsPerMinute());
    }
    return null; // anónimo fuera del login (register, refresh, health): sin límite por ahora
  }

  /**
   * Cubeta de N fichas que se repone completa cada minuto ({@code refillIntervally}): exactamente N
   * requests por ventana de 1 minuto. Con {@code refillGreedy} se repondría una ficha cada 60/N s y
   * el request N+1 podría pasar si los anteriores tardaron unos segundos.
   */
  private static BucketConfiguration perMinute(long requests) {
    return BucketConfiguration.builder()
        .addLimit(l -> l.capacity(requests).refillIntervally(requests, Duration.ofMinutes(1)))
        .build();
  }

  private record Limit(String key, long requestsPerMinute) {}
}
