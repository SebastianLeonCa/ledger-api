package com.sebastianleon.ledger.common.web;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.UUID;
import java.util.regex.Pattern;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Correlation id: cada request lleva un {@code X-Request-Id} (el del cliente si es válido, o uno
 * nuevo). Va en el MDC, así aparece en cada línea de log de ese request, y vuelve en la respuesta,
 * así el cliente puede reportarlo ("falló el request abc-123") y lo encontramos en los logs.
 *
 * <p>Corre primero que todo (incluso antes de Spring Security) para que también los 401 y 429
 * tengan id.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RequestIdFilter extends OncePerRequestFilter {

  public static final String HEADER = "X-Request-Id";
  public static final String MDC_KEY = "requestId";

  /** No confiamos en cualquier valor del cliente: podría inyectar texto en los logs. */
  private static final Pattern VALID = Pattern.compile("[A-Za-z0-9_-]{8,64}");

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    String incoming = request.getHeader(HEADER);
    String requestId =
        incoming != null && VALID.matcher(incoming).matches()
            ? incoming
            : UUID.randomUUID().toString();
    MDC.put(MDC_KEY, requestId);
    response.setHeader(HEADER, requestId);
    try {
      chain.doFilter(request, response);
    } finally {
      MDC.remove(MDC_KEY); // los hilos de Tomcat se reutilizan
    }
  }
}
