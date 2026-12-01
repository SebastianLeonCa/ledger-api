package com.sebastianleon.ledger.audit;

import static com.sebastianleon.ledger.TestApi.as;
import static com.sebastianleon.ledger.TestApi.deposit;
import static com.sebastianleon.ledger.TestApi.openAccount;
import static com.sebastianleon.ledger.TwoFactorTestSupport.currentCode;
import static com.sebastianleon.ledger.TwoFactorTestSupport.userWithTwoFactor;
import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import com.sebastianleon.ledger.MutableClock;
import com.sebastianleon.ledger.OwnerJdbc;
import com.sebastianleon.ledger.TestApi;
import com.sebastianleon.ledger.TestClockConfig;
import com.sebastianleon.ledger.TestcontainersConfig;
import com.sebastianleon.ledger.TwoFactorTestSupport.TwoFactorUser;
import com.sebastianleon.ledger.auth.TotpService;
import io.restassured.RestAssured;
import io.restassured.http.ContentType;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.flyway.FlywayConnectionDetails;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

/** Cada login, transferencia y cambio de 2FA queda en audit_events, que es append-only. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import({TestcontainersConfig.class, TestClockConfig.class})
@ActiveProfiles("test")
class AuditIT {

  @LocalServerPort int port;
  @Autowired JdbcTemplate jdbc;
  @Autowired MutableClock clock;
  @Autowired TotpService totp;
  @Autowired FlywayConnectionDetails ownerDatabase;

  @BeforeEach
  void setUp() {
    RestAssured.port = port;
  }

  @Test
  void loginsTransfersAndTwoFactorChangesAreAudited() {
    TwoFactorUser user = userWithTwoFactor(totp, clock);
    UUID userId = userId(user.email());

    // Login fallido, login con 2FA y transferencia.
    login(user.email(), "not the password!");
    String mfaToken = login(user.email(), TestApi.PASSWORD).extract().path("mfaToken");
    given()
        .contentType(ContentType.JSON)
        .body(Map.of("mfaToken", mfaToken, "code", currentCode(totp, clock, user.secret())))
        .post("/api/v1/auth/2fa/verify")
        .then()
        .statusCode(200);
    String from = openAccount(user.token(), "PEN");
    String to = openAccount(TestApi.newUserToken(), "PEN");
    deposit(user.token(), from, 10_000, "PEN").statusCode(201);
    TestApi.transfer(user.token(), from, to, 2_500, "PEN").statusCode(201);
    // Una transferencia que falla (rollback) NO debe auditarse. Monto menor al umbral de step-up
    // (100000) pero mayor al saldo (7500): falla por fondos insuficientes.
    TestApi.transfer(user.token(), from, to, 50_000, "PEN").statusCode(422);

    List<String> expected =
        List.of(
            "LOGIN_SUCCEEDED", // el login con contraseña al crear el usuario (sin 2FA todavía)
            "TWO_FACTOR_ENABLED",
            "LOGIN_FAILED",
            "MFA_CHALLENGE_ISSUED",
            "LOGIN_SUCCEEDED",
            "DEPOSIT_COMPLETED",
            "TRANSFER_COMPLETED");
    // La escritura es asíncrona (después del commit): esperamos a que lleguen.
    await()
        .atMost(Duration.ofSeconds(10))
        .untilAsserted(() -> assertThat(actions(userId)).containsAll(expected));
    assertThat(actions(userId)).filteredOn("TRANSFER_COMPLETED"::equals).hasSize(1);

    Map<String, Object> transfer =
        jdbc.queryForMap(
            "select resource_id, ip, metadata::text as metadata from audit_events"
                + " where actor_id = ? and action = 'TRANSFER_COMPLETED'",
            userId);
    assertThat(transfer.get("ip")).isNotNull();
    assertThat((String) transfer.get("metadata")).contains("\"amount\": 2500").contains(from);
  }

  @Test
  @SuppressWarnings("unchecked")
  void activityEndpointPagesTheUsersOwnEvents() {
    TwoFactorUser user = userWithTwoFactor(totp, clock);
    clock.advance(Duration.ofSeconds(1));
    TestApi.as(user.token())
        .body(Map.of("password", TestApi.PASSWORD, "code", currentCode(totp, clock, user.secret())))
        .post("/api/v1/auth/2fa/disable")
        .then()
        .statusCode(204);
    UUID userId = userId(user.email());
    await()
        .atMost(Duration.ofSeconds(10))
        .until(() -> actions(userId).contains("TWO_FACTOR_DISABLED"));

    // Recorre todas las páginas de a 1: ningún evento repetido ni perdido, el más reciente primero.
    List<String> seen = new java.util.ArrayList<>();
    String cursor = null;
    do {
      var request = as(user.token()).queryParam("limit", 1);
      if (cursor != null) {
        request.queryParam("cursor", cursor);
      }
      Map<String, Object> page =
          request.get("/api/v1/me/activity").then().statusCode(200).extract().as(Map.class);
      List<Map<String, Object>> items = (List<Map<String, Object>>) page.get("items");
      assertThat(items).hasSizeLessThanOrEqualTo(1);
      items.forEach(i -> seen.add((String) i.get("action")));
      cursor = (String) page.get("nextCursor");
    } while (cursor != null);

    assertThat(seen.getFirst()).isEqualTo("TWO_FACTOR_DISABLED");
    assertThat(seen)
        .containsExactlyInAnyOrder("TWO_FACTOR_DISABLED", "TWO_FACTOR_ENABLED", "LOGIN_SUCCEEDED");
    // Otro usuario no ve estos eventos.
    as(TestApi.newUserToken())
        .get("/api/v1/me/activity")
        .then()
        .statusCode(200)
        .body(
            "items.action",
            org.hamcrest.Matchers.not(org.hamcrest.Matchers.hasItem("TWO_FACTOR_DISABLED")));
  }

  @Test
  void auditLogIsAppendOnlyForTheAppAndTheOwner() {
    String token = TestApi.newUserToken();
    UUID userId =
        jdbc.queryForObject("select id from users order by created_at desc limit 1", UUID.class);
    await().atMost(Duration.ofSeconds(10)).until(() -> !actions(userId).isEmpty());

    // Capa 1: el rol de la app no tiene permiso.
    assertThatThrownBy(
            () -> jdbc.update("update audit_events set action = 'X' where actor_id = ?", userId))
        .isInstanceOf(DataAccessException.class)
        .rootCause()
        .hasMessageContaining("permission denied for table audit_events");
    assertThatThrownBy(() -> jdbc.update("delete from audit_events where actor_id = ?", userId))
        .rootCause()
        .hasMessageContaining("permission denied for table audit_events");
    // Capa 2: el rol dueño choca con el trigger.
    JdbcTemplate owner = OwnerJdbc.create(ownerDatabase);
    assertThatThrownBy(() -> owner.update("delete from audit_events where actor_id = ?", userId))
        .rootCause()
        .hasMessageContaining("audit_events is append-only: DELETE");
    assertThat(token).isNotBlank();
  }

  private List<String> actions(UUID userId) {
    return jdbc.queryForList(
        "select action from audit_events where actor_id = ? order by created_at, id",
        String.class,
        userId);
  }

  private UUID userId(String email) {
    return jdbc.queryForObject("select id from users where email = ?", UUID.class, email);
  }

  private static io.restassured.response.ValidatableResponse login(String email, String password) {
    return given()
        .contentType(ContentType.JSON)
        .body(Map.of("email", email, "password", password))
        .post("/api/v1/auth/login")
        .then();
  }
}
