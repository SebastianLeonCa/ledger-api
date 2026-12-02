package com.sebastianleon.ledger.demo;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasSize;

import com.sebastianleon.ledger.TestApi;
import com.sebastianleon.ledger.TestcontainersConfig;
import io.restassured.RestAssured;
import io.restassured.http.ContentType;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = "ledger.demo.enabled=true")
@Import(TestcontainersConfig.class)
@ActiveProfiles("test")
class DemoDataIT {

  @LocalServerPort int port;
  @Autowired DemoProperties demo;
  @Autowired DemoDataInitializer initializer;
  @Autowired JdbcTemplate jdbc;

  @BeforeEach
  void setUp() {
    RestAssured.port = port;
  }

  @Test
  void demoUserCanLogInAndSeesAccountsWithHistory() {
    String token = login();

    given()
        .auth()
        .oauth2(token)
        .get("/api/v1/accounts")
        .then()
        .statusCode(200)
        .body("", hasSize(2))
        // 2500.00 - 45.50 + 20.00 - 120.00 = 2354.50
        .body("find { it.currency == 'PEN' }.balance", equalTo(235_450));
    String pen =
        given()
            .auth()
            .oauth2(token)
            .get("/api/v1/accounts")
            .then()
            .extract()
            .path("find { it.currency == 'PEN' }.id");
    given()
        .auth()
        .oauth2(token)
        .get("/api/v1/accounts/{id}/transactions", pen)
        .then()
        .statusCode(200)
        .body("items", hasSize(4));
  }

  @Test
  void seedingTwiceDoesNotDuplicateAnything() {
    int before = jdbc.queryForObject("select count(*) from journal_entries", Integer.class);

    initializer.seed();

    assertThat(jdbc.queryForObject("select count(*) from journal_entries", Integer.class))
        .isEqualTo(before);
    assertThat(
            jdbc.queryForObject(
                "select count(*) from users where email = ?", Integer.class, demo.email()))
        .isEqualTo(1);
  }

  @Test
  void demoAccountCannotChangeTwoFactor() {
    TestApi.as(login())
        .post("/api/v1/auth/2fa/setup")
        .then()
        .statusCode(403)
        .body("code", equalTo("FORBIDDEN"));
  }

  private String login() {
    return given()
        .contentType(ContentType.JSON)
        .body(Map.of("email", demo.email(), "password", demo.password()))
        .post("/api/v1/auth/login")
        .then()
        .statusCode(200)
        .extract()
        .path("accessToken");
  }
}
