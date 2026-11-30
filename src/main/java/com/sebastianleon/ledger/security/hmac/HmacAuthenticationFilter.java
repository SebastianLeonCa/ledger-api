package com.sebastianleon.ledger.security.hmac;

import com.sebastianleon.ledger.common.error.ErrorCode;
import com.sebastianleon.ledger.security.ProblemSecurityHandler;
import com.sebastianleon.ledger.security.hmac.ApiClientService.ResolvedClient;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.Optional;
import java.util.regex.Pattern;
import org.springframework.http.HttpHeaders;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.context.SecurityContextHolderStrategy;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Autentica requests firmados con HMAC (header X-Key-Id). Si el header no está, no hace nada y el
 * request sigue al filtro de JWT.
 *
 * <p>Orden de las validaciones: primero lo barato (headers, timestamp), luego la firma, y el nonce
 * al final: así un request sin firma válida no puede "gastar" nonces de un cliente legítimo.
 */
public class HmacAuthenticationFilter extends OncePerRequestFilter {

  public static final String KEY_ID = "X-Key-Id";
  public static final String TIMESTAMP = "X-Timestamp";
  public static final String NONCE = "X-Nonce";
  public static final String SIGNATURE = "X-Signature";

  private static final Pattern NONCE_FORMAT = Pattern.compile("[A-Za-z0-9_-]{16,128}");

  private final ApiClientService clients;
  private final NonceStore nonces;
  private final HmacProperties props;
  private final Clock clock;
  private final ProblemSecurityHandler problems;
  private final SecurityContextHolderStrategy contextHolder =
      SecurityContextHolder.getContextHolderStrategy();

  public HmacAuthenticationFilter(
      ApiClientService clients,
      NonceStore nonces,
      HmacProperties props,
      Clock clock,
      ProblemSecurityHandler problems) {
    this.clients = clients;
    this.nonces = nonces;
    this.props = props;
    this.clock = clock;
    this.problems = problems;
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    String keyId = request.getHeader(KEY_ID);
    if (keyId == null) {
      chain.doFilter(request, response);
      return;
    }
    if (request.getHeader(HttpHeaders.AUTHORIZATION) != null) {
      reject(response, ErrorCode.INVALID_SIGNATURE, "Use either a bearer token or HMAC, not both");
      return;
    }
    String timestamp = request.getHeader(TIMESTAMP);
    String nonce = request.getHeader(NONCE);
    String signature = request.getHeader(SIGNATURE);
    if (timestamp == null || nonce == null || signature == null) {
      reject(response, ErrorCode.INVALID_SIGNATURE, "Missing HMAC headers");
      return;
    }
    if (!NONCE_FORMAT.matcher(nonce).matches()) {
      reject(response, ErrorCode.INVALID_SIGNATURE, "Nonce must be 16-128 URL-safe characters");
      return;
    }
    Optional<Instant> signedAt = parseEpochSeconds(timestamp);
    if (signedAt.isEmpty()) {
      reject(response, ErrorCode.INVALID_SIGNATURE, "X-Timestamp must be Unix epoch seconds");
      return;
    }
    if (Duration.between(signedAt.get(), clock.instant()).abs().compareTo(props.maxClockSkew())
        > 0) {
      reject(response, ErrorCode.SIGNATURE_EXPIRED, "X-Timestamp is outside the allowed window");
      return;
    }

    CachedBodyHttpServletRequest cached;
    try {
      cached = CachedBodyHttpServletRequest.of(request, props.maxBodySize().toBytes());
    } catch (CachedBodyHttpServletRequest.BodyTooLargeException e) {
      reject(response, ErrorCode.MALFORMED_REQUEST, "Request body too large");
      return;
    }

    // Cliente inexistente, revocado o firma incorrecta: mismo error, para no revelar cuál fue.
    Optional<ResolvedClient> client = clients.resolveActive(keyId);
    if (client.isEmpty()) {
      reject(response, ErrorCode.INVALID_SIGNATURE, "Invalid signature");
      return;
    }
    byte[] secret = client.get().secret();
    try {
      String canonical =
          CanonicalRequest.build(
              request.getMethod(),
              request.getRequestURI(),
              request.getQueryString(),
              timestamp,
              nonce,
              cached.body());
      if (!CanonicalRequest.verify(secret, canonical, signature)) {
        reject(response, ErrorCode.INVALID_SIGNATURE, "Invalid signature");
        return;
      }
    } finally {
      Arrays.fill(secret, (byte) 0); // no dejar el secreto en memoria más de lo necesario
    }
    if (!nonces.markUsed(keyId, nonce)) {
      reject(response, ErrorCode.REPLAYED_REQUEST, "This nonce was already used");
      return;
    }

    SecurityContext context = contextHolder.createEmptyContext();
    context.setAuthentication(new HmacAuthenticationToken(client.get().ownerId(), keyId));
    contextHolder.setContext(context);
    chain.doFilter(cached, response);
  }

  private void reject(HttpServletResponse response, ErrorCode code, String detail)
      throws IOException {
    problems.write(response, code, detail);
  }

  private static Optional<Instant> parseEpochSeconds(String value) {
    try {
      return Optional.of(Instant.ofEpochSecond(Long.parseLong(value)));
    } catch (RuntimeException e) {
      return Optional.empty();
    }
  }
}
