package com.sebastianleon.ledger;

import static io.restassured.RestAssured.given;

import com.sebastianleon.ledger.auth.TotpService;
import io.restassured.http.ContentType;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Registra usuarios con 2FA y genera códigos TOTP válidos para el reloj del test. */
public final class TwoFactorTestSupport {

  private TwoFactorTestSupport() {}

  public record TwoFactorUser(
      String email, String token, String secret, List<String> recoveryCodes) {}

  public static TwoFactorUser userWithTwoFactor(TotpService totp, MutableClock clock) {
    String email = "mfa-" + UUID.randomUUID() + "@example.com";
    given()
        .contentType(ContentType.JSON)
        .body(Map.of("email", email, "password", TestApi.PASSWORD))
        .post("/api/v1/auth/register")
        .then()
        .statusCode(201);
    String token =
        given()
            .contentType(ContentType.JSON)
            .body(Map.of("email", email, "password", TestApi.PASSWORD))
            .post("/api/v1/auth/login")
            .then()
            .statusCode(200)
            .extract()
            .path("accessToken");
    String secret =
        TestApi.as(token)
            .post("/api/v1/auth/2fa/setup")
            .then()
            .statusCode(200)
            .extract()
            .path("secret");
    List<String> codes =
        TestApi.as(token)
            .body(Map.of("code", currentCode(totp, clock, secret)))
            .post("/api/v1/auth/2fa/enable")
            .then()
            .statusCode(200)
            .extract()
            .path("recoveryCodes");
    // El código de este intervalo ya se usó al activar: el siguiente paso usa un intervalo nuevo.
    clock.advance(Duration.ofSeconds(30));
    return new TwoFactorUser(email, token, secret, codes);
  }

  public static String currentCode(TotpService totp, MutableClock clock, String secret) {
    return totp.codeAt(secret, Math.floorDiv(clock.instant().getEpochSecond(), 30));
  }
}
