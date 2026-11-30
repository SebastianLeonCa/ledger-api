package com.sebastianleon.ledger.common.error;

/** Excepción de dominio que se traduce a un ProblemDetail con su {@link ErrorCode}. */
public class ApiException extends RuntimeException {

  private final ErrorCode errorCode;

  public ApiException(ErrorCode errorCode, String detail) {
    super(detail);
    this.errorCode = errorCode;
  }

  public ErrorCode errorCode() {
    return errorCode;
  }
}
