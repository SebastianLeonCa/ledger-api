package com.sebastianleon.ledger.common.error;

import java.net.URI;
import org.springframework.http.ProblemDetail;

/** Fábrica de ProblemDetail con el formato del API: type, title, status, detail y code. */
public final class Problems {

  static final String TYPE_BASE = "https://ledger-api/errors/";

  private Problems() {}

  public static ProblemDetail of(ErrorCode code, String detail) {
    ProblemDetail problem = ProblemDetail.forStatusAndDetail(code.status(), detail);
    problem.setType(URI.create(TYPE_BASE + code.name().toLowerCase().replace('_', '-')));
    problem.setTitle(code.title());
    problem.setProperty("code", code.name());
    return problem;
  }
}
