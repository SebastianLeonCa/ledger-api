package com.sebastianleon.ledger.security.hmac;

import static com.sebastianleon.ledger.TestApi.as;
import static com.sebastianleon.ledger.TestApi.deposit;
import static com.sebastianleon.ledger.TestApi.newUserToken;
import static com.sebastianleon.ledger.TestApi.openAccount;
import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasKey;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;

import com.sebastianleon.ledger.HmacTestClient;
import com.sebastianleon.ledger.TestcontainersConfig;
import io.restassured.RestAssured;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TestcontainersConfig.class)
@ActiveProfiles("test")
class HmacAuthIT {

  @LocalServerPort int port;
  @Autowired JdbcTemplate jdbc;

  private String userToken;
  private HmacTestClient client;

  @BeforeEach
  void setUp() {
    RestAssured.port = port;
    userToken = newUserToken();
    client = HmacTestClient.create(userToken, "merchant backend");
  }

  @Test
  void signedRequestActsAsTheOwner() {
    String account = openAccount(userToken, "PEN");

    client
        .signedGet("/api/v1/accounts")
        .get("/api/v1/accounts")
        .then()
        .statusCode(200)
        .body("", hasSize(1))
        .body("[0].id", equalTo(account));
  }

  @Test
  void replayedRequestIsRejected() {
    Map<String, String> headers = client.headers("GET", "/api/v1/me", null, "");

    given().headers(headers).get("/api/v1/me").then().statusCode(200);
    given()
        .headers(headers)
        .get("/api/v1/me")
        .then()
        .statusCode(401)
        .contentType("application/problem+json")
        .body("code", equalTo("REPLAYED_REQUEST"));
  }

  @Test
  void changingOneByteOfTheBodyInvalidatesTheSignature() {
    String from = openAccount(userToken, "PEN");
    String to = openAccount(newUserToken(), "PEN");
    deposit(userToken, from, 10_000, "PEN").statusCode(201);
    String body =
        "{\"fromAccountId\":\""
            + from
            + "\",\"toAccountId\":\""
            + to
            + "\",\"amount\":100,\"currency\":\"PEN\"}";
    String tampered = body.replace("\"amount\":100", "\"amount\":900");
    Map<String, String> headers = client.headers("POST", "/api/v1/transfers", null, body);

    given()
        .headers(headers)
        .header("Idempotency-Key", UUID.randomUUID().toString())
        .contentType("application/json")
        .body(tampered)
        .post("/api/v1/transfers")
        .then()
        .statusCode(401)
        .body("code", equalTo("INVALID_SIGNATURE"));

    // Con el body original la misma transferencia sí pasa (y respeta la idempotencia).
    client
        .signed("POST", "/api/v1/transfers", body)
        .header("Idempotency-Key", UUID.randomUUID().toString())
        .post("/api/v1/transfers")
        .then()
        .statusCode(201)
        .body("amount", equalTo(100));
    as(userToken).get("/api/v1/accounts/{id}", from).then().body("balance", equalTo(9_900));
  }

  @Test
  void timestampOutsideTheWindowIsRejected() {
    Map<String, String> old =
        client.headers(
            "GET",
            "/api/v1/me",
            null,
            "",
            Instant.now().minusSeconds(301),
            "nonce-" + UUID.randomUUID());

    given()
        .headers(old)
        .get("/api/v1/me")
        .then()
        .statusCode(401)
        .body("code", equalTo("SIGNATURE_EXPIRED"));
  }

  @Test
  void unknownOrRevokedClientIsRejectedWithTheSameError() {
    HmacTestClient unknown = new HmacTestClient("ak_does_not_exist", "whatever");
    unknown
        .signedGet("/api/v1/me")
        .get("/api/v1/me")
        .then()
        .statusCode(401)
        .body("code", equalTo("INVALID_SIGNATURE"));

    String id = as(userToken).get("/api/v1/api-clients").then().extract().path("[0].id");
    as(userToken).delete("/api/v1/api-clients/{id}", id).then().statusCode(204);
    client
        .signedGet("/api/v1/me")
        .get("/api/v1/me")
        .then()
        .statusCode(401)
        .body("code", equalTo("INVALID_SIGNATURE"));
  }

  @Test
  void apiClientsCannotManageApiClients() {
    client
        .signed("POST", "/api/v1/api-clients", "{\"name\":\"nested\"}")
        .post("/api/v1/api-clients")
        .then()
        .statusCode(403)
        .body("code", equalTo("FORBIDDEN"));
  }

  @Test
  void secretIsStoredEncryptedAndNeverListed() {
    as(userToken)
        .get("/api/v1/api-clients")
        .then()
        .statusCode(200)
        .body("[0].keyId", equalTo(client.keyId()))
        .body("[0]", not(hasKey("secret")));

    byte[] stored =
        jdbc.queryForObject(
            "select secret_ciphertext from api_clients where key_id = ?",
            byte[].class,
            client.keyId());
    assertThat(new String(stored, StandardCharsets.ISO_8859_1)).doesNotContain(client.secret());
  }

  @Test
  void signRequestScriptProducesValidSignatures() throws IOException, InterruptedException {
    ProcessBuilder script =
        // Args extra de curl después del PATH: no deben confundirse con el BODY.
        new ProcessBuilder(
                "bash", "scripts/sign-request.sh", "GET", "/api/v1/me", "-w", "\nHTTP %{http_code}")
            .redirectErrorStream(true);
    script.environment().put("KEY_ID", client.keyId());
    script.environment().put("SECRET", client.secret());
    script.environment().put("BASE_URL", "http://localhost:" + port);
    Process process = script.start();
    assertThat(process.waitFor(30, TimeUnit.SECONDS)).isTrue();
    String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);

    assertThat(process.exitValue()).as(output).isZero();
    assertThat(output).contains("\"email\"").doesNotContain("\"code\"").endsWith("HTTP 200");
  }
}
