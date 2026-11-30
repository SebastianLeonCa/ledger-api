package com.sebastianleon.ledger.auth;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.notNullValue;

import com.sebastianleon.ledger.TestcontainersConfig;
import io.restassured.RestAssured;
import io.restassured.http.ContentType;
import io.restassured.response.ValidatableResponse;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TestcontainersConfig.class)
@ActiveProfiles("test")
@ExtendWith(OutputCaptureExtension.class)
class AuthFlowIT {

  private static final String PASSWORD = "correct horse battery staple";

  @LocalServerPort int port;
  @Autowired JdbcTemplate jdbc;
  @Autowired JwtEncoder jwtEncoder;
  @Autowired TokenService tokenService;

  @BeforeEach
  void setUp() {
    RestAssured.port = port;
  }

  @Test
  void registerLoginMeRefreshAndReuseOfRotatedTokenRevokesFamily(CapturedOutput output) {
    String email = uniqueEmail();
    register(email, PASSWORD).statusCode(201).body("email", equalTo(email));

    Map<String, Object> login = login(email, PASSWORD).statusCode(200).extract().as(Map.class);
    String access1 = (String) login.get("accessToken");
    String refresh1 = (String) login.get("refreshToken");
    assertThat(login).containsEntry("tokenType", "Bearer").containsEntry("expiresIn", 900);

    given()
        .auth()
        .oauth2(access1)
        .get("/api/v1/me")
        .then()
        .statusCode(200)
        .body("email", equalTo(email))
        .body("id", notNullValue());

    Map<String, Object> refreshed = refresh(refresh1).statusCode(200).extract().as(Map.class);
    String refresh2 = (String) refreshed.get("refreshToken");
    assertThat(refresh2).isNotEqualTo(refresh1);
    given()
        .auth()
        .oauth2((String) refreshed.get("accessToken"))
        .get("/api/v1/me")
        .then()
        .statusCode(200);

    // Reuso del token ya rotado: 401 y toda la familia queda revocada, incluido refresh2.
    refresh(refresh1)
        .statusCode(401)
        .contentType("application/problem+json")
        .body("code", equalTo("INVALID_REFRESH_TOKEN"));
    refresh(refresh2).statusCode(401).body("code", equalTo("INVALID_REFRESH_TOKEN"));

    Integer activeTokens =
        jdbc.queryForObject(
            "select count(*) from refresh_tokens t join users u on u.id = t.user_id"
                + " where u.email = ? and t.revoked_at is null",
            Integer.class,
            email);
    assertThat(activeTokens).isZero();

    // Nada sensible en texto plano en los logs.
    assertThat(output.getAll())
        .doesNotContain(PASSWORD)
        .doesNotContain(refresh1)
        .doesNotContain(refresh2)
        .doesNotContain(access1);
  }

  @Test
  void databaseStoresOnlyHashes() {
    String email = uniqueEmail();
    register(email, PASSWORD).statusCode(201);
    String refresh = login(email, PASSWORD).extract().path("refreshToken");

    String passwordHash =
        jdbc.queryForObject("select password_hash from users where email = ?", String.class, email);
    assertThat(passwordHash).startsWith("$2a$12$").doesNotContain(PASSWORD);

    String tokenHash =
        jdbc.queryForObject(
            "select t.token_hash from refresh_tokens t join users u on u.id = t.user_id"
                + " where u.email = ?",
            String.class,
            email);
    assertThat(tokenHash).isEqualTo(tokenService.hashRefreshToken(refresh)).isNotEqualTo(refresh);
  }

  @Test
  void meWithoutTokenReturns401ProblemDetail() {
    given()
        .get("/api/v1/me")
        .then()
        .statusCode(401)
        .contentType("application/problem+json")
        .header("WWW-Authenticate", "Bearer")
        .body("code", equalTo("UNAUTHORIZED"));
  }

  @Test
  void meWithExpiredTokenReturns401ProblemDetail() {
    Instant issuedAt = Instant.now().minusSeconds(3600);
    JwtClaimsSet claims =
        JwtClaimsSet.builder()
            .issuer("ledger-api")
            .subject(UUID.randomUUID().toString())
            .issuedAt(issuedAt)
            .expiresAt(issuedAt.plusSeconds(900))
            .build();
    String expired =
        jwtEncoder
            .encode(
                JwtEncoderParameters.from(JwsHeader.with(SignatureAlgorithm.RS256).build(), claims))
            .getTokenValue();

    given()
        .auth()
        .oauth2(expired)
        .get("/api/v1/me")
        .then()
        .statusCode(401)
        .contentType("application/problem+json")
        .body("code", equalTo("UNAUTHORIZED"));
  }

  @Test
  void unknownEmailAndWrongPasswordReturnTheSameError() {
    String email = uniqueEmail();
    register(email, PASSWORD).statusCode(201);

    String wrongPassword =
        login(email, "not the password!").statusCode(401).extract().body().asString();
    String unknownEmail =
        login(uniqueEmail(), "not the password!").statusCode(401).extract().body().asString();

    assertThat(wrongPassword).isEqualTo(unknownEmail).contains("INVALID_CREDENTIALS");
  }

  @Test
  void fiveFailedLoginsLockTheAccountTemporarily() {
    String email = uniqueEmail();
    register(email, PASSWORD).statusCode(201);
    for (int i = 0; i < 5; i++) {
      login(email, "not the password!").statusCode(401);
    }

    // Con la contraseña correcta sigue bloqueado, con el mismo error genérico.
    login(email, PASSWORD).statusCode(401).body("code", equalTo("INVALID_CREDENTIALS"));
    Integer lockoutCount =
        jdbc.queryForObject(
            "select lockout_count from users where email = ? and locked_until > now()",
            Integer.class,
            email);
    assertThat(lockoutCount).isEqualTo(1);
  }

  @Test
  void logoutRevokesTheFamily() {
    String email = uniqueEmail();
    register(email, PASSWORD).statusCode(201);
    String refresh = login(email, PASSWORD).extract().path("refreshToken");

    given()
        .contentType(ContentType.JSON)
        .body(Map.of("refreshToken", refresh))
        .post("/api/v1/auth/logout")
        .then()
        .statusCode(204);

    refresh(refresh).statusCode(401);
  }

  @Test
  void duplicateEmailIsRejectedCaseInsensitively() {
    String email = uniqueEmail();
    register(email, PASSWORD).statusCode(201);

    register(email.toUpperCase(), PASSWORD)
        .statusCode(409)
        .body("code", equalTo("EMAIL_ALREADY_REGISTERED"));
  }

  @Test
  void shortPasswordAndInvalidEmailAreRejected() {
    register(uniqueEmail(), "short")
        .statusCode(400)
        .body("code", equalTo("VALIDATION_FAILED"))
        .body("errors[0].field", equalTo("password"));
    register("not-an-email", PASSWORD).statusCode(400).body("errors[0].field", equalTo("email"));
  }

  private static ValidatableResponse register(String email, String password) {
    return given()
        .contentType(ContentType.JSON)
        .body(Map.of("email", email, "password", password))
        .post("/api/v1/auth/register")
        .then();
  }

  private static ValidatableResponse login(String email, String password) {
    return given()
        .contentType(ContentType.JSON)
        .body(Map.of("email", email, "password", password))
        .post("/api/v1/auth/login")
        .then();
  }

  private static ValidatableResponse refresh(String refreshToken) {
    return given()
        .contentType(ContentType.JSON)
        .body(Map.of("refreshToken", refreshToken))
        .post("/api/v1/auth/refresh")
        .then();
  }

  private static String uniqueEmail() {
    return "user-" + UUID.randomUUID() + "@example.com";
  }
}
