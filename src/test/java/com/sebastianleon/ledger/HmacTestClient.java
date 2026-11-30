package com.sebastianleon.ledger;

import static io.restassured.RestAssured.given;

import com.sebastianleon.ledger.security.hmac.CanonicalRequest;
import io.restassured.specification.RequestSpecification;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** Firma requests en tests de integración, igual que lo haría un api_client real. */
public record HmacTestClient(String keyId, String secret) {

  public Map<String, String> headers(String method, String path, String query, String body) {
    return headers(method, path, query, body, Instant.now(), UUID.randomUUID().toString());
  }

  public Map<String, String> headers(
      String method, String path, String query, String body, Instant timestamp, String nonce) {
    String ts = String.valueOf(timestamp.getEpochSecond());
    String canonical =
        CanonicalRequest.build(
            method, path, query, ts, nonce, body.getBytes(StandardCharsets.UTF_8));
    Map<String, String> headers = new LinkedHashMap<>();
    headers.put("X-Key-Id", keyId);
    headers.put("X-Timestamp", ts);
    headers.put("X-Nonce", nonce);
    headers.put(
        "X-Signature", CanonicalRequest.sign(secret.getBytes(StandardCharsets.UTF_8), canonical));
    return headers;
  }

  public RequestSpecification signed(String method, String path, String body) {
    return given()
        .headers(headers(method, path, null, body))
        .contentType("application/json")
        .body(body);
  }

  public RequestSpecification signedGet(String path) {
    return given().headers(headers("GET", path, null, ""));
  }

  public static HmacTestClient create(String userToken, String name) {
    Map<String, Object> created =
        TestApi.as(userToken)
            .body(Map.of("name", name))
            .post("/api/v1/api-clients")
            .then()
            .statusCode(201)
            .extract()
            .as(Map.class);
    return new HmacTestClient((String) created.get("keyId"), (String) created.get("secret"));
  }
}
