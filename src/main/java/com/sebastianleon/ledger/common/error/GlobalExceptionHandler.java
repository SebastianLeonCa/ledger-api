package com.sebastianleon.ledger.common.error;

import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.TypeMismatchException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.ServletRequestBindingException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/**
 * Traduce cualquier excepción a {@code application/problem+json} (RFC 7807). Extiende
 * ResponseEntityExceptionHandler para que los errores propios de Spring MVC (JSON inválido, 404,
 * 405) también salgan con el mismo formato y nuestro {@code code}.
 */
@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

  private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

  @ExceptionHandler(ApiException.class)
  ResponseEntity<ProblemDetail> handleApiException(ApiException ex) {
    ProblemDetail problem = Problems.of(ex.errorCode(), ex.getMessage());
    return ResponseEntity.status(problem.getStatus()).body(problem);
  }

  @ExceptionHandler(Exception.class)
  ResponseEntity<ProblemDetail> handleUnexpected(Exception ex) {
    // Nunca devolvemos el mensaje interno al cliente: puede filtrar detalles de la implementación.
    log.error("Unexpected error", ex);
    ProblemDetail problem = Problems.of(ErrorCode.INTERNAL_ERROR, "An unexpected error occurred");
    return ResponseEntity.status(problem.getStatus()).body(problem);
  }

  @Override
  protected ResponseEntity<Object> handleMethodArgumentNotValid(
      MethodArgumentNotValidException ex,
      HttpHeaders headers,
      HttpStatusCode status,
      WebRequest request) {
    List<FieldViolation> violations =
        ex.getBindingResult().getFieldErrors().stream()
            .map(e -> new FieldViolation(e.getField(), e.getDefaultMessage()))
            .toList();
    ProblemDetail problem =
        Problems.of(ErrorCode.VALIDATION_FAILED, "One or more fields are invalid");
    problem.setProperty("errors", violations);
    return ResponseEntity.status(problem.getStatus()).headers(headers).body(problem);
  }

  @Override
  protected ResponseEntity<Object> handleHttpMessageNotReadable(
      HttpMessageNotReadableException ex,
      HttpHeaders headers,
      HttpStatusCode status,
      WebRequest request) {
    ProblemDetail problem =
        Problems.of(ErrorCode.MALFORMED_REQUEST, "Request body is missing or malformed");
    return ResponseEntity.status(problem.getStatus()).headers(headers).body(problem);
  }

  @Override
  protected ResponseEntity<Object> handleNoResourceFoundException(
      NoResourceFoundException ex, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
    ProblemDetail problem = Problems.of(ErrorCode.RESOURCE_NOT_FOUND, "Resource not found");
    return ResponseEntity.status(problem.getStatus()).headers(headers).body(problem);
  }

  @Override
  protected ResponseEntity<Object> handleHttpRequestMethodNotSupported(
      HttpRequestMethodNotSupportedException ex,
      HttpHeaders headers,
      HttpStatusCode status,
      WebRequest request) {
    ProblemDetail problem =
        Problems.of(ErrorCode.METHOD_NOT_ALLOWED, "Method " + ex.getMethod() + " not allowed");
    return ResponseEntity.status(problem.getStatus()).headers(headers).body(problem);
  }

  /** Path o query param con tipo inválido, p. ej. un id que no es UUID. */
  @Override
  protected ResponseEntity<Object> handleTypeMismatch(
      TypeMismatchException ex, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
    String name = ex.getPropertyName() == null ? "parameter" : ex.getPropertyName();
    ProblemDetail problem = Problems.of(ErrorCode.MALFORMED_REQUEST, "Invalid value for " + name);
    return ResponseEntity.status(problem.getStatus()).headers(headers).body(problem);
  }

  /** Falta un header o un parámetro obligatorio. */
  @Override
  protected ResponseEntity<Object> handleServletRequestBindingException(
      ServletRequestBindingException ex,
      HttpHeaders headers,
      HttpStatusCode status,
      WebRequest request) {
    ProblemDetail problem =
        Problems.of(ErrorCode.MALFORMED_REQUEST, "Missing required header or parameter");
    return ResponseEntity.status(problem.getStatus()).headers(headers).body(problem);
  }

  /** Un campo inválido dentro de un error VALIDATION_FAILED. */
  public record FieldViolation(String field, String message) {}
}
