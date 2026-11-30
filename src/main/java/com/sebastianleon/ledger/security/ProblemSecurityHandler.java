package com.sebastianleon.ledger.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sebastianleon.ledger.common.error.ErrorCode;
import com.sebastianleon.ledger.common.error.Problems;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.stereotype.Component;

/**
 * Los errores de Spring Security ocurren en los filtros, antes de llegar al
 * {@code @RestControllerAdvice}, así que aquí escribimos el ProblemDetail a mano.
 */
@Component
public class ProblemSecurityHandler implements AuthenticationEntryPoint, AccessDeniedHandler {

  private final ObjectMapper objectMapper;

  public ProblemSecurityHandler(ObjectMapper objectMapper) {
    this.objectMapper = objectMapper;
  }

  @Override
  public void commence(
      HttpServletRequest request,
      HttpServletResponse response,
      AuthenticationException authException)
      throws IOException {
    // No decimos si el token faltaba, venció o tenía mala firma: el cliente solo necesita saber
    // que debe refrescar o volver a hacer login.
    response.setHeader(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
    write(
        response, Problems.of(ErrorCode.UNAUTHORIZED, "Missing, invalid or expired access token"));
  }

  @Override
  public void handle(
      HttpServletRequest request,
      HttpServletResponse response,
      AccessDeniedException accessDeniedException)
      throws IOException {
    write(response, Problems.of(ErrorCode.FORBIDDEN, "Access denied"));
  }

  /** Para filtros propios (HMAC, rate limit) que rechazan antes de llegar al controller. */
  public void write(HttpServletResponse response, ErrorCode code, String detail)
      throws IOException {
    write(response, Problems.of(code, detail));
  }

  private void write(HttpServletResponse response, ProblemDetail problem) throws IOException {
    response.setStatus(problem.getStatus());
    response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
    objectMapper.writeValue(response.getOutputStream(), problem);
  }
}
