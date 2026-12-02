package com.sebastianleon.ledger.audit;

import com.sebastianleon.ledger.security.hmac.HmacAuthenticationToken;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpHeaders;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * Punto único para auditar: completa IP, User-Agent y por dónde llegó el request (JWT o api_client)
 * y publica el evento. Quién lo guarda es {@link AuditEventListener}, dentro de la transacción.
 */
@Component
public class AuditPublisher {

  private static final int MAX_USER_AGENT = 512;

  private final ApplicationEventPublisher events;
  private final Clock clock;

  public AuditPublisher(ApplicationEventPublisher events, Clock clock) {
    this.events = events;
    this.clock = clock;
  }

  public void publish(AuditAction action, UUID actorId, Object resourceId) {
    publish(action, actorId, resourceId, Map.of());
  }

  public void publish(
      AuditAction action, UUID actorId, Object resourceId, Map<String, ?> metadata) {
    Map<String, Object> enriched = new LinkedHashMap<>(metadata);
    Authentication auth = SecurityContextHolder.getContext().getAuthentication();
    if (auth instanceof HmacAuthenticationToken hmac) {
      enriched.put("apiClientKeyId", hmac.keyId());
    }
    HttpServletRequest request = currentRequest();
    events.publishEvent(
        new AuditEvent(
            actorId,
            action,
            resourceId == null ? null : resourceId.toString(),
            request == null ? null : request.getRemoteAddr(),
            request == null ? null : truncate(request.getHeader(HttpHeaders.USER_AGENT)),
            enriched,
            clock.instant().truncatedTo(ChronoUnit.MICROS)));
  }

  private static HttpServletRequest currentRequest() {
    return RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attrs
        ? attrs.getRequest()
        : null;
  }

  private static String truncate(String value) {
    return value == null || value.length() <= MAX_USER_AGENT
        ? value
        : value.substring(0, MAX_USER_AGENT);
  }
}
