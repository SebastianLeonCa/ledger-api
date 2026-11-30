package com.sebastianleon.ledger.security.ratelimit;

import static com.sebastianleon.ledger.TestApi.PASSWORD;
import static com.sebastianleon.ledger.TestApi.newUserToken;
import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.notNullValue;

import com.sebastianleon.ledger.TestcontainersConfig;
import io.restassured.RestAssured;
import io.restassured.http.ContentType;
import io.restassured.response.Response;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.context.ActiveProfiles;

/** Con los límites reales de producción (el perfil test sube el del login para los demás tests). */
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = "ledger.rate-limit.login-requests-per-minute=10")
@Import(TestcontainersConfig.class)
@ActiveProfiles("test")
class RateLimitIT {

  @LocalServerPort int port;
  @Autowired StringRedisTemplate redis;

  @BeforeEach
  void setUp() {
    RestAssured.port = port;
    // Cada test empieza con las cubetas del login vacías (todos los requests vienen de 127.0.0.1).
    var keys = redis.keys("rl:login:*");
    if (keys != null && !keys.isEmpty()) {
      redis.delete(keys);
    }
  }

  @Test
  void request101InAMinuteReturns429() {
    String token = newUserToken();
    for (int i = 1; i <= 100; i++) {
      Response ok = given().auth().oauth2(token).get("/api/v1/me");
      assertThat(ok.statusCode()).as("request %d", i).isEqualTo(200);
      assertThat(ok.header("X-RateLimit-Remaining")).isEqualTo(String.valueOf(100 - i));
    }

    given()
        .auth()
        .oauth2(token)
        .get("/api/v1/me")
        .then()
        .statusCode(429)
        .contentType("application/problem+json")
        .header("Retry-After", notNullValue())
        .header("X-RateLimit-Remaining", "0")
        .body("code", equalTo("RATE_LIMITED"));
    // Otro usuario tiene su propia cubeta.
    given().auth().oauth2(newUserToken()).get("/api/v1/me").then().statusCode(200);
  }

  @Test
  void loginIsLimitedTo10PerMinutePerIp() {
    for (int i = 1; i <= 10; i++) {
      assertThat(login().statusCode()).as("login %d", i).isEqualTo(401);
    }
    Response limited = login();

    assertThat(limited.statusCode()).isEqualTo(429);
    assertThat(Integer.parseInt(limited.header("Retry-After"))).isBetween(1, 60);
    assertThat(limited.jsonPath().getString("code")).isEqualTo("RATE_LIMITED");
  }

  private static Response login() {
    return given()
        .contentType(ContentType.JSON)
        .body(Map.of("email", "nobody@example.com", "password", PASSWORD))
        .post("/api/v1/auth/login");
  }
}
