package com.sebastianleon.ledger;

import static io.restassured.RestAssured.given;

import io.restassured.http.ContentType;
import io.restassured.response.ValidatableResponse;
import io.restassured.specification.RequestSpecification;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Helpers HTTP para tests de integración: registrar usuarios y llamar endpoints autenticados. */
public final class TestApi {

  public static final String PASSWORD = "correct horse battery staple";

  private TestApi() {}

  /** Registra un usuario nuevo y devuelve su access token. */
  public static String newUserToken() {
    String email = "user-" + UUID.randomUUID() + "@example.com";
    given()
        .contentType(ContentType.JSON)
        .body(Map.of("email", email, "password", PASSWORD))
        .post("/api/v1/auth/register")
        .then()
        .statusCode(201);
    return given()
        .contentType(ContentType.JSON)
        .body(Map.of("email", email, "password", PASSWORD))
        .post("/api/v1/auth/login")
        .then()
        .statusCode(200)
        .extract()
        .path("accessToken");
  }

  public static RequestSpecification as(String token) {
    return given().auth().oauth2(token).contentType(ContentType.JSON);
  }

  public static String openAccount(String token, String currency) {
    return as(token)
        .body(Map.of("currency", currency))
        .post("/api/v1/accounts")
        .then()
        .statusCode(201)
        .extract()
        .path("id");
  }

  public static ValidatableResponse deposit(
      String token, String accountId, long amount, String currency) {
    return as(token)
        .header("Idempotency-Key", UUID.randomUUID().toString())
        .body(Map.of("amount", amount, "currency", currency))
        .post("/api/v1/accounts/{id}/deposits", accountId)
        .then();
  }

  public static ValidatableResponse transfer(
      String token, String from, String to, long amount, String currency) {
    Map<String, Object> body = new HashMap<>();
    body.put("fromAccountId", from);
    body.put("toAccountId", to);
    body.put("amount", amount);
    body.put("currency", currency);
    body.put("description", "test transfer");
    return as(token)
        .header("Idempotency-Key", UUID.randomUUID().toString())
        .body(body)
        .post("/api/v1/transfers")
        .then();
  }
}
