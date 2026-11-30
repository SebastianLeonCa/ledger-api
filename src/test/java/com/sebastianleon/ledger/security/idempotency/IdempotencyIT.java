package com.sebastianleon.ledger.security.idempotency;

import static com.sebastianleon.ledger.TestApi.as;
import static com.sebastianleon.ledger.TestApi.deposit;
import static com.sebastianleon.ledger.TestApi.newUserToken;
import static com.sebastianleon.ledger.TestApi.openAccount;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.equalTo;

import com.sebastianleon.ledger.TestcontainersConfig;
import io.restassured.RestAssured;
import io.restassured.response.Response;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TestcontainersConfig.class)
@ActiveProfiles("test")
class IdempotencyIT {

  private static final Logger log = LoggerFactory.getLogger(IdempotencyIT.class);

  @LocalServerPort int port;
  @Autowired JdbcTemplate jdbc;

  private String token;
  private String from;
  private String to;

  @BeforeEach
  void setUp() {
    RestAssured.port = port;
    token = newUserToken();
    from = openAccount(token, "PEN");
    to = openAccount(newUserToken(), "PEN");
    deposit(token, from, 10_000, "PEN").statusCode(201);
  }

  /** Criterio de aceptación del sprint 3; se repite para darle más oportunidades a una carrera. */
  @RepeatedTest(10)
  void tenParallelRequestsWithTheSameKeyProduceExactlyOneTransfer() throws Exception {
    String key = UUID.randomUUID().toString();
    int parallel = 10;
    ExecutorService pool = Executors.newFixedThreadPool(parallel);
    CountDownLatch start = new CountDownLatch(1);
    List<Future<Response>> futures = new ArrayList<>();
    for (int i = 0; i < parallel; i++) {
      futures.add(
          pool.submit(() -> {
            start.await();
            return transfer(key, 1_000);
          }));
    }
    start.countDown();
    List<Integer> statuses = new ArrayList<>();
    for (Future<Response> f : futures) {
      statuses.add(f.get().statusCode());
    }
    pool.shutdown();

    log.info(
        "Idempotency run: {} parallel requests, {} x 201, {} x 409, {} transfers executed",
        parallel,
        statuses.stream().filter(s -> s == 201).count(),
        statuses.stream().filter(s -> s == 409).count(),
        transferEntries());
    // Exactamente un asiento TRANSFER y el saldo se movió una sola vez.
    assertThat(transferEntries()).isEqualTo(1);
    as(token).get("/api/v1/accounts/{id}", from).then().body("balance", equalTo(9_000));
    // Cada respuesta es 201 (original o repetida) o 409 (la original seguía en curso).
    assertThat(statuses).allMatch(s -> s == 201 || s == 409).contains(201);
  }

  @Test
  void retryReturnsTheStoredResponseWithoutExecutingAgain() {
    String key = UUID.randomUUID().toString();

    Response first = transfer(key, 1_500);
    Response retry = transfer(key, 1_500);

    assertThat(first.statusCode()).isEqualTo(201);
    assertThat(first.header("Idempotent-Replayed")).isEqualTo("false");
    assertThat(retry.statusCode()).isEqualTo(201);
    assertThat(retry.header("Idempotent-Replayed")).isEqualTo("true");
    assertThat(retry.asString()).isEqualTo(first.asString());
    assertThat(transferEntries()).isEqualTo(1);
  }

  @Test
  void sameKeyWithDifferentBodyIsRejected() {
    String key = UUID.randomUUID().toString();
    transfer(key, 100).then().statusCode(201);

    transfer(key, 200)
        .then()
        .statusCode(422)
        .contentType("application/problem+json")
        .body("code", equalTo("IDEMPOTENCY_KEY_REUSED"));
    assertThat(transferEntries()).isEqualTo(1);
  }

  @Test
  void businessErrorsAreStoredAndReplayedToo() {
    String key = UUID.randomUUID().toString();
    transfer(key, 50_000).then().statusCode(422).body("code", equalTo("INSUFFICIENT_FUNDS"));

    // Aunque ahora sí alcanza el saldo, la misma key repite el resultado original.
    deposit(token, from, 100_000, "PEN").statusCode(201);
    Response retry = transfer(key, 50_000);

    assertThat(retry.statusCode()).isEqualTo(422);
    assertThat(retry.header("Idempotent-Replayed")).isEqualTo("true");
    assertThat(retry.jsonPath().getString("code")).isEqualTo("INSUFFICIENT_FUNDS");
    assertThat(transferEntries()).isZero();
  }

  @Test
  void keysAreScopedPerUser() {
    String key = UUID.randomUUID().toString();
    String otherToken = newUserToken();
    String otherFrom = openAccount(otherToken, "PEN");
    deposit(otherToken, otherFrom, 1_000, "PEN").statusCode(201);

    transfer(key, 100).then().statusCode(201);
    as(otherToken)
        .header("Idempotency-Key", key)
        .body(body(otherFrom, 100))
        .post("/api/v1/transfers")
        .then()
        .statusCode(201)
        .header("Idempotent-Replayed", "false");
  }

  private Response transfer(String key, long amount) {
    return as(token)
        .header("Idempotency-Key", key)
        .body(body(from, amount))
        .post("/api/v1/transfers");
  }

  private Map<String, Object> body(String source, long amount) {
    return Map.of("fromAccountId", source, "toAccountId", to, "amount", amount, "currency", "PEN");
  }

  private int transferEntries() {
    return jdbc.queryForObject(
        "select count(*) from postings p join journal_entries je on je.id = p.journal_entry_id"
            + " where p.account_id = ?::uuid and je.type = 'TRANSFER'",
        Integer.class,
        from);
  }
}
