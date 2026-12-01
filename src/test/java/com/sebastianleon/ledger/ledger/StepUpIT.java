package com.sebastianleon.ledger.ledger;

import static com.sebastianleon.ledger.TestApi.as;
import static com.sebastianleon.ledger.TestApi.deposit;
import static com.sebastianleon.ledger.TestApi.newUserToken;
import static com.sebastianleon.ledger.TestApi.openAccount;
import static com.sebastianleon.ledger.TwoFactorTestSupport.currentCode;
import static com.sebastianleon.ledger.TwoFactorTestSupport.userWithTwoFactor;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;

import com.sebastianleon.ledger.HmacTestClient;
import com.sebastianleon.ledger.MutableClock;
import com.sebastianleon.ledger.TestClockConfig;
import com.sebastianleon.ledger.TestcontainersConfig;
import com.sebastianleon.ledger.TwoFactorTestSupport.TwoFactorUser;
import com.sebastianleon.ledger.auth.TotpService;
import io.restassured.RestAssured;
import io.restassured.response.ValidatableResponse;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

/** Transferencias mayores a 1,000.00 (100000) exigen X-TOTP-Code. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import({TestcontainersConfig.class, TestClockConfig.class})
@ActiveProfiles("test")
class StepUpIT {

  private static final long LARGE = 150_000;
  private static final long THRESHOLD = 100_000;

  @LocalServerPort int port;
  @Autowired MutableClock clock;
  @Autowired TotpService totp;

  private String destination;

  @BeforeEach
  void setUp() {
    RestAssured.port = port;
    destination = openAccount(newUserToken(), "PEN");
  }

  @Test
  void transferAtTheThresholdDoesNotNeedACode() {
    String token = newUserToken();
    String from = funded(token);

    transfer(token, from, THRESHOLD, UUID.randomUUID().toString(), null).statusCode(201);
  }

  @Test
  void largeTransferWithoutTwoFactorIsForbidden() {
    String token = newUserToken();
    String from = funded(token);

    transfer(token, from, LARGE, UUID.randomUUID().toString(), null)
        .statusCode(403)
        .contentType("application/problem+json")
        .body("code", equalTo("STEP_UP_REQUIRED"))
        .body("detail", containsString("Enable two-factor"));
  }

  @Test
  void largeTransferNeedsAValidUnusedCode() {
    TwoFactorUser user = userWithTwoFactor(totp, clock);
    String from = funded(user.token());
    String key = UUID.randomUUID().toString();

    // Sin código → 403. Ese 403 NO se guarda en la idempotencia...
    transfer(user.token(), from, LARGE, key, null)
        .statusCode(403)
        .body("code", equalTo("STEP_UP_REQUIRED"));
    // ...así que la misma key con el código correcto se ejecuta (no repite el 403).
    String code = currentCode(totp, clock, user.secret());
    transfer(user.token(), from, LARGE, key, code)
        .statusCode(201)
        .header("Idempotent-Replayed", "false")
        .body("amount", equalTo((int) LARGE));

    // Reintento idéntico: respuesta guardada, sin volver a pedir (ni gastar) el código.
    transfer(user.token(), from, LARGE, key, code)
        .statusCode(201)
        .header("Idempotent-Replayed", "true");
    // Otra transferencia con el mismo código (mismo intervalo): ya se usó.
    transfer(user.token(), from, LARGE, UUID.randomUUID().toString(), code)
        .statusCode(403)
        .body("detail", containsString("already used"));
    // Código incorrecto.
    clock.advance(Duration.ofSeconds(30));
    transfer(user.token(), from, LARGE, UUID.randomUUID().toString(), "000000").statusCode(403);
    // Código del nuevo intervalo: pasa.
    transfer(
            user.token(),
            from,
            LARGE,
            UUID.randomUUID().toString(),
            currentCode(totp, clock, user.secret()))
        .statusCode(201);
  }

  @Test
  void apiClientsCannotMakeLargeTransfers() {
    String token = newUserToken();
    String from = funded(token);
    HmacTestClient client = HmacTestClient.create(token, "merchant");

    String large = body(from, LARGE);
    client
        .signed("POST", "/api/v1/transfers", large)
        .header("Idempotency-Key", UUID.randomUUID().toString())
        .post("/api/v1/transfers")
        .then()
        .statusCode(403)
        .body("code", equalTo("STEP_UP_REQUIRED"));
    String small = body(from, 5_000);
    client
        .signed("POST", "/api/v1/transfers", small)
        .header("Idempotency-Key", UUID.randomUUID().toString())
        .post("/api/v1/transfers")
        .then()
        .statusCode(201);
  }

  private String funded(String token) {
    String account = openAccount(token, "PEN");
    deposit(token, account, 1_000_000, "PEN").statusCode(201);
    return account;
  }

  private String body(String from, long amount) {
    return "{\"fromAccountId\":\""
        + from
        + "\",\"toAccountId\":\""
        + destination
        + "\",\"amount\":"
        + amount
        + ",\"currency\":\"PEN\"}";
  }

  private ValidatableResponse transfer(
      String token, String from, long amount, String key, String totpCode) {
    var request =
        as(token)
            .header("Idempotency-Key", key)
            .body(
                Map.of(
                    "fromAccountId", from,
                    "toAccountId", destination,
                    "amount", amount,
                    "currency", "PEN"));
    if (totpCode != null) {
      request.header("X-TOTP-Code", totpCode);
    }
    return request.post("/api/v1/transfers").then();
  }
}
