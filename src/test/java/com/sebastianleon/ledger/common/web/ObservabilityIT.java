package com.sebastianleon.ledger.common.web;

import static com.sebastianleon.ledger.TestApi.deposit;
import static com.sebastianleon.ledger.TestApi.newUserToken;
import static com.sebastianleon.ledger.TestApi.openAccount;
import static com.sebastianleon.ledger.TestApi.transfer;
import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.matchesPattern;

import com.sebastianleon.ledger.TestcontainersConfig;
import io.restassured.RestAssured;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.autoconfigure.actuate.observability.AutoConfigureObservability;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalManagementPort;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

/**
 * Configuración de prod para el borde: actuator en un puerto de gestión aparte, /health público,
 * CORS restringido, HSTS detrás de un proxy HTTPS y X-Request-Id.
 */
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = {
      "management.server.port=0",
      "management.endpoints.web.exposure.include=health,prometheus",
      "ledger.cors.allowed-origins=https://app.example.com"
    })
@Import(TestcontainersConfig.class)
@ActiveProfiles("test")
// Los tests de Spring Boot desactivan los exportadores de métricas; aquí los queremos reales.
@AutoConfigureObservability
class ObservabilityIT {

  @LocalServerPort int port;
  @LocalManagementPort int managementPort;

  @BeforeEach
  void setUp() {
    RestAssured.port = port;
  }

  @Test
  void everyResponseCarriesARequestId() {
    given().get("/health").then().header("X-Request-Id", matchesPattern("[0-9a-f-]{36}"));
    given()
        .header("X-Request-Id", "client-req-12345")
        .get("/api/v1/me")
        .then()
        .statusCode(401)
        .header("X-Request-Id", "client-req-12345");
    // Un valor inválido (podría inyectar texto en los logs) se reemplaza por uno nuevo.
    given()
        .header("X-Request-Id", "bad id\nINJECTED")
        .get("/health")
        .then()
        .header("X-Request-Id", matchesPattern("[0-9a-f-]{36}"));
  }

  @Test
  void healthIsPublicOnTheMainPortAndActuatorIsNot() {
    given().get("/health").then().statusCode(200).body("status", equalTo("UP"));
    // En el puerto público, actuator no existe (sin token es 401; lo importante es que no da 200).
    assertThat(given().get("/actuator/prometheus").statusCode()).isNotEqualTo(200);
  }

  @Test
  void prometheusOnlyOnTheManagementPortWithTransferMetrics() {
    String token = newUserToken();
    String from = openAccount(token, "PEN");
    String to = openAccount(newUserToken(), "PEN");
    deposit(token, from, 1_000, "PEN").statusCode(201);
    transfer(token, from, to, 500, "PEN").statusCode(201);
    // Falla por fondos (quedan 500) con un monto bajo el umbral de step-up.
    transfer(token, from, to, 5_000, "PEN").statusCode(422);

    String metrics =
        given()
            .port(managementPort)
            .get("/actuator/prometheus")
            .then()
            .statusCode(200)
            .extract()
            .asString();

    assertThat(metrics)
        .containsPattern("(?m)^transfers_total(\\{[^}]*\\})? [1-9]")
        .contains("transfers_failed_total{reason=\"INSUFFICIENT_FUNDS\"")
        .contains("transfer_duration_seconds_bucket");
  }

  @Test
  void hstsIsSentWhenTheProxySaysTheRequestWasHttps() {
    // Fly termina TLS y reenvía por HTTP con X-Forwarded-Proto: https (desde una IP interna).
    given()
        .header("X-Forwarded-Proto", "https")
        .get("/health")
        .then()
        .header("Strict-Transport-Security", containsString("max-age="))
        .header("X-Content-Type-Options", "nosniff");
    // Por HTTP plano no se envía HSTS (no tendría efecto).
    assertThat(given().get("/health").header("Strict-Transport-Security")).isNull();
  }

  @Test
  void corsOnlyAllowsConfiguredOrigins() {
    given()
        .header("Origin", "https://app.example.com")
        .header("Access-Control-Request-Method", "POST")
        .options("/api/v1/transfers")
        .then()
        .statusCode(200)
        .header("Access-Control-Allow-Origin", "https://app.example.com");
    given()
        .header("Origin", "https://evil.example.com")
        .header("Access-Control-Request-Method", "POST")
        .options("/api/v1/transfers")
        .then()
        .statusCode(403);
  }

  @Test
  void swaggerUiAndOpenApiArePublic() {
    given()
        .get("/v3/api-docs")
        .then()
        .statusCode(200)
        .body("components.securitySchemes.bearerAuth.scheme", equalTo("bearer"))
        .body("paths", org.hamcrest.Matchers.hasKey("/api/v1/transfers"));
    given().get("/swagger-ui/index.html").then().statusCode(200);
  }
}
