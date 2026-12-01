package com.sebastianleon.ledger.auth;

import static com.sebastianleon.ledger.TwoFactorTestSupport.currentCode;
import static com.sebastianleon.ledger.TwoFactorTestSupport.userWithTwoFactor;
import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.startsWith;

import com.sebastianleon.ledger.MutableClock;
import com.sebastianleon.ledger.TestApi;
import com.sebastianleon.ledger.TestClockConfig;
import com.sebastianleon.ledger.TestcontainersConfig;
import com.sebastianleon.ledger.TwoFactorTestSupport.TwoFactorUser;
import io.restassured.RestAssured;
import io.restassured.http.ContentType;
import io.restassured.response.ValidatableResponse;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

/** Login en dos pasos con un reloj controlado (criterio de aceptación del sprint 4). */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import({TestcontainersConfig.class, TestClockConfig.class})
@ActiveProfiles("test")
class TwoFactorIT {

  @LocalServerPort int port;
  @Autowired MutableClock clock;
  @Autowired TotpService totp;
  @Autowired JdbcTemplate jdbc;

  @BeforeEach
  void setUp() {
    RestAssured.port = port;
  }

  @Test
  void setupReturnsSecretOtpauthUriAndQr() {
    String token = TestApi.newUserToken();

    TestApi.as(token)
        .post("/api/v1/auth/2fa/setup")
        .then()
        .statusCode(200)
        .body("otpauthUri", startsWith("otpauth://totp/"))
        .body("qrCodeDataUri", startsWith("data:image/png;base64,"));
    // Hasta confirmar con un código, el 2FA no está activo: el login sigue dando tokens directo.
    assertThat(
            jdbc.queryForObject(
                "select count(*) from users where totp_enabled_at is not null"
                    + " and id = (select id from users order by created_at desc limit 1)",
                Integer.class))
        .isZero();
  }

  @Test
  void enableRequiresAValidCode() {
    String token = TestApi.newUserToken();
    TestApi.as(token).post("/api/v1/auth/2fa/setup").then().statusCode(200);

    TestApi.as(token)
        .body(Map.of("code", "000000"))
        .post("/api/v1/auth/2fa/enable")
        .then()
        .statusCode(422)
        .body("code", equalTo("INVALID_TOTP_CODE"));
  }

  @Test
  void twoStepLoginWithFixedClock() {
    TwoFactorUser user = userWithTwoFactor(totp, clock);
    assertThat(user.recoveryCodes()).hasSize(10);

    // Paso 1: contraseña correcta → desafío, NO tokens.
    Map<String, Object> step1 = login(user.email()).statusCode(200).extract().as(Map.class);
    assertThat(step1).containsEntry("mfaRequired", true).doesNotContainKey("accessToken");
    String mfaToken = (String) step1.get("mfaToken");

    // El mfa_token no sirve como access token.
    given().auth().oauth2(mfaToken).get("/api/v1/me").then().statusCode(401);

    // Paso 2: código del intervalo actual → tokens que funcionan.
    String accessToken =
        verify(mfaToken, Map.of("code", currentCode(totp, clock, user.secret())))
            .statusCode(200)
            .extract()
            .path("accessToken");
    given()
        .auth()
        .oauth2(accessToken)
        .get("/api/v1/me")
        .then()
        .statusCode(200)
        .body("email", equalTo(user.email()));

    // El mfa_token es de un solo uso.
    verify(mfaToken, Map.of("code", currentCode(totp, clock, user.secret())))
        .statusCode(401)
        .body("code", equalTo("MFA_VERIFICATION_FAILED"));
  }

  @Test
  void reusingTheSameTotpCodeFails() {
    TwoFactorUser user = userWithTwoFactor(totp, clock);
    String code = currentCode(totp, clock, user.secret());

    verify(mfaToken(user), Map.of("code", code)).statusCode(200);
    // Mismo intervalo, mismo código, nuevo login: rechazado aunque matemáticamente sea válido.
    verify(mfaToken(user), Map.of("code", code))
        .statusCode(401)
        .body("code", equalTo("MFA_VERIFICATION_FAILED"));

    // En el siguiente intervalo, el nuevo código sí funciona.
    clock.advance(Duration.ofSeconds(30));
    verify(mfaToken(user), Map.of("code", currentCode(totp, clock, user.secret()))).statusCode(200);
  }

  @Test
  void recoveryCodeWorksExactlyOnce() {
    TwoFactorUser user = userWithTwoFactor(totp, clock);
    String recovery = user.recoveryCodes().getFirst();

    verify(mfaToken(user), Map.of("recoveryCode", recovery.toLowerCase())).statusCode(200);
    verify(mfaToken(user), Map.of("recoveryCode", recovery))
        .statusCode(401)
        .body("code", equalTo("MFA_VERIFICATION_FAILED"));
    // Los otros 9 siguen sirviendo.
    verify(mfaToken(user), Map.of("recoveryCode", user.recoveryCodes().get(1))).statusCode(200);
  }

  @Test
  void challengeIsInvalidatedAfterFiveWrongCodes() {
    TwoFactorUser user = userWithTwoFactor(totp, clock);
    String mfaToken = mfaToken(user);
    for (int i = 0; i < 5; i++) {
      verify(mfaToken, Map.of("code", "000000")).statusCode(401);
    }

    // Ni siquiera el código correcto sirve ya con ese token: hay que volver a poner la contraseña.
    verify(mfaToken, Map.of("code", currentCode(totp, clock, user.secret())))
        .statusCode(401)
        .body("detail", equalTo("Two-factor challenge expired, log in again"));
  }

  @Test
  void disableRequiresPasswordAndCode() {
    TwoFactorUser user = userWithTwoFactor(totp, clock);
    String code = currentCode(totp, clock, user.secret());

    TestApi.as(user.token())
        .body(Map.of("password", "wrong password here", "code", code))
        .post("/api/v1/auth/2fa/disable")
        .then()
        .statusCode(422)
        .body("code", equalTo("REAUTHENTICATION_FAILED"));
    // El intento fallido no "gastó" el código (rollback): sigue sirviendo.
    TestApi.as(user.token())
        .body(Map.of("password", TestApi.PASSWORD, "code", code))
        .post("/api/v1/auth/2fa/disable")
        .then()
        .statusCode(204);

    login(user.email()).statusCode(200).body("accessToken", org.hamcrest.Matchers.notNullValue());
  }

  @Test
  void verifyNeedsExactlyOneFactor() {
    TwoFactorUser user = userWithTwoFactor(totp, clock);
    Map<String, Object> both = new HashMap<>();
    both.put("code", currentCode(totp, clock, user.secret()));
    both.put("recoveryCode", user.recoveryCodes().getFirst());

    verify(mfaToken(user), both).statusCode(400).body("code", equalTo("VALIDATION_FAILED"));
    TestApi.as(user.token())
        .get("/api/v1/me/activity")
        .then()
        .statusCode(200)
        .body("items", org.hamcrest.Matchers.not(hasSize(0)));
  }

  private String mfaToken(TwoFactorUser user) {
    return login(user.email()).statusCode(200).extract().path("mfaToken");
  }

  private static ValidatableResponse login(String email) {
    return given()
        .contentType(ContentType.JSON)
        .body(Map.of("email", email, "password", TestApi.PASSWORD))
        .post("/api/v1/auth/login")
        .then();
  }

  private static ValidatableResponse verify(String mfaToken, Map<String, Object> factor) {
    Map<String, Object> body = new HashMap<>(factor);
    body.put("mfaToken", mfaToken);
    return given().contentType(ContentType.JSON).body(body).post("/api/v1/auth/2fa/verify").then();
  }
}
