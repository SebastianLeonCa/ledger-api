package com.sebastianleon.ledger;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.equalTo;

import io.restassured.RestAssured;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TestcontainersConfig.class)
@ActiveProfiles("test")
class HealthEndpointIT {

  @LocalServerPort int port;

  @Autowired Flyway flyway;

  @BeforeEach
  void setUp() {
    RestAssured.port = port;
  }

  @Test
  void healthIsUp() {
    given().when().get("/actuator/health").then().statusCode(200).body("status", equalTo("UP"));
  }

  @Test
  void flywayAppliedInitialMigration() {
    assertThat(flyway.info().applied()).extracting(m -> m.getVersion().getVersion()).contains("1");
  }

  @Test
  void unknownProtectedRouteRequiresAuthentication() {
    given()
        .when()
        .get("/api/v1/does-not-exist")
        .then()
        .statusCode(401)
        .contentType("application/problem+json")
        .body("code", equalTo("UNAUTHORIZED"));
  }
}
