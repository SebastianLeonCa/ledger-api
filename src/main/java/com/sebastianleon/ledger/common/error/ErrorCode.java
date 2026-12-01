package com.sebastianleon.ledger.common.error;

import org.springframework.http.HttpStatus;

/**
 * Códigos de error estables del API. El cliente debe decidir con {@code code}, nunca con el texto
 * de {@code detail}, que puede cambiar.
 */
public enum ErrorCode {
  VALIDATION_FAILED(HttpStatus.BAD_REQUEST, "Validation failed"),
  MALFORMED_REQUEST(HttpStatus.BAD_REQUEST, "Malformed request"),
  RESOURCE_NOT_FOUND(HttpStatus.NOT_FOUND, "Resource not found"),
  METHOD_NOT_ALLOWED(HttpStatus.METHOD_NOT_ALLOWED, "Method not allowed"),
  UNAUTHORIZED(HttpStatus.UNAUTHORIZED, "Unauthorized"),
  FORBIDDEN(HttpStatus.FORBIDDEN, "Forbidden"),
  INVALID_CREDENTIALS(HttpStatus.UNAUTHORIZED, "Invalid credentials"),
  INVALID_REFRESH_TOKEN(HttpStatus.UNAUTHORIZED, "Invalid refresh token"),
  EMAIL_ALREADY_REGISTERED(HttpStatus.CONFLICT, "Email already registered"),
  IDEMPOTENCY_KEY_REQUIRED(HttpStatus.BAD_REQUEST, "Idempotency-Key header required"),
  INVALID_CURSOR(HttpStatus.BAD_REQUEST, "Invalid cursor"),
  ACCOUNT_NOT_FOUND(HttpStatus.NOT_FOUND, "Account not found"),
  ACCOUNT_ALREADY_EXISTS(HttpStatus.CONFLICT, "Account already exists"),
  ACCOUNT_INACTIVE(HttpStatus.UNPROCESSABLE_ENTITY, "Account inactive"),
  UNSUPPORTED_CURRENCY(HttpStatus.UNPROCESSABLE_ENTITY, "Unsupported currency"),
  CURRENCY_MISMATCH(HttpStatus.UNPROCESSABLE_ENTITY, "Currency mismatch"),
  INSUFFICIENT_FUNDS(HttpStatus.UNPROCESSABLE_ENTITY, "Insufficient funds"),
  SAME_ACCOUNT(HttpStatus.UNPROCESSABLE_ENTITY, "Same account"),
  DEPOSIT_LIMIT_EXCEEDED(HttpStatus.UNPROCESSABLE_ENTITY, "Deposit limit exceeded"),
  IDEMPOTENCY_KEY_REUSED(HttpStatus.UNPROCESSABLE_ENTITY, "Idempotency key reused"),
  REQUEST_IN_PROGRESS(HttpStatus.CONFLICT, "Request in progress"),
  INVALID_SIGNATURE(HttpStatus.UNAUTHORIZED, "Invalid signature"),
  SIGNATURE_EXPIRED(HttpStatus.UNAUTHORIZED, "Signature expired"),
  REPLAYED_REQUEST(HttpStatus.UNAUTHORIZED, "Replayed request"),
  API_CLIENT_NOT_FOUND(HttpStatus.NOT_FOUND, "API client not found"),
  RATE_LIMITED(HttpStatus.TOO_MANY_REQUESTS, "Too many requests"),
  STEP_UP_REQUIRED(HttpStatus.FORBIDDEN, "Step-up authentication required"),
  MFA_VERIFICATION_FAILED(HttpStatus.UNAUTHORIZED, "Two-factor verification failed"),
  INVALID_TOTP_CODE(HttpStatus.UNPROCESSABLE_ENTITY, "Invalid TOTP code"),
  REAUTHENTICATION_FAILED(HttpStatus.UNPROCESSABLE_ENTITY, "Re-authentication failed"),
  TWO_FACTOR_ALREADY_ENABLED(HttpStatus.CONFLICT, "Two-factor already enabled"),
  TWO_FACTOR_NOT_ENABLED(HttpStatus.CONFLICT, "Two-factor not enabled"),
  TWO_FACTOR_SETUP_REQUIRED(HttpStatus.CONFLICT, "Two-factor setup required"),
  INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "Internal error");

  private final HttpStatus status;
  private final String title;

  ErrorCode(HttpStatus status, String title) {
    this.status = status;
    this.title = title;
  }

  public HttpStatus status() {
    return status;
  }

  public String title() {
    return title;
  }
}
