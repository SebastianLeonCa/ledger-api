package com.sebastianleon.ledger.ledger;

import static com.sebastianleon.ledger.TestApi.as;
import static com.sebastianleon.ledger.TestApi.deposit;
import static com.sebastianleon.ledger.TestApi.newUserToken;
import static com.sebastianleon.ledger.TestApi.openAccount;
import static com.sebastianleon.ledger.TestApi.transfer;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;

import com.sebastianleon.ledger.TestcontainersConfig;
import io.restassured.RestAssured;
import java.util.List;
import java.util.Map;
import java.util.UUID;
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
class LedgerFlowIT {

  @LocalServerPort int port;
  @Autowired ReconciliationService reconciliation;

  @BeforeEach
  void setUp() {
    RestAssured.port = port;
  }

  @Test
  void depositTransferAndHistory() {
    String alice = newUserToken();
    String bob = newUserToken();
    String aliceAccount = openAccount(alice, "PEN");
    String bobAccount = openAccount(bob, "PEN");

    deposit(alice, aliceAccount, 10_000, "PEN")
        .statusCode(201)
        .body("balanceAfter", equalTo(10_000));
    transfer(alice, aliceAccount, bobAccount, 2_500, "PEN")
        .statusCode(201)
        .body("fromBalanceAfter", equalTo(7_500))
        .body("amount", equalTo(2_500));

    as(alice).get("/api/v1/accounts/{id}", aliceAccount).then().body("balance", equalTo(7_500));
    as(bob).get("/api/v1/accounts/{id}", bobAccount).then().body("balance", equalTo(2_500));

    // Historial de Alice, lo más reciente primero: la transferencia (-2500) y el depósito (+10000).
    as(alice)
        .get("/api/v1/accounts/{id}/transactions", aliceAccount)
        .then()
        .statusCode(200)
        .body("items", hasSize(2))
        .body("items[0].type", equalTo("TRANSFER"))
        .body("items[0].amount", equalTo(-2_500))
        .body("items[1].type", equalTo("DEPOSIT"))
        .body("items[1].amount", equalTo(10_000))
        .body("nextCursor", nullValue());
    as(bob)
        .get("/api/v1/accounts/{id}/transactions", bobAccount)
        .then()
        .body("items", hasSize(1))
        .body("items[0].amount", equalTo(2_500));

    assertThat(reconciliation.reconcile().isClean()).isTrue();
  }

  @Test
  void historyIsPaginatedByCursorWithoutGapsOrDuplicates() {
    String token = newUserToken();
    String account = openAccount(token, "PEN");
    for (int i = 1; i <= 5; i++) {
      deposit(token, account, i * 100L, "PEN").statusCode(201);
    }

    Map<String, Object> page1 =
        as(token)
            .queryParam("limit", 2)
            .get("/api/v1/accounts/{id}/transactions", account)
            .then()
            .statusCode(200)
            .extract()
            .as(Map.class);
    Map<String, Object> page2 =
        as(token)
            .queryParam("limit", 2)
            .queryParam("cursor", page1.get("nextCursor"))
            .get("/api/v1/accounts/{id}/transactions", account)
            .then()
            .extract()
            .as(Map.class);
    Map<String, Object> page3 =
        as(token)
            .queryParam("limit", 2)
            .queryParam("cursor", page2.get("nextCursor"))
            .get("/api/v1/accounts/{id}/transactions", account)
            .then()
            .extract()
            .as(Map.class);

    assertThat(amounts(page1)).containsExactly(500, 400);
    assertThat(amounts(page2)).containsExactly(300, 200);
    assertThat(amounts(page3)).containsExactly(100);
    assertThat(page3.get("nextCursor")).isNull();
  }

  @Test
  void transferErrorsUseStableCodes() {
    String alice = newUserToken();
    String bob = newUserToken();
    String alicePen = openAccount(alice, "PEN");
    String aliceUsd = openAccount(alice, "USD");
    String bobPen = openAccount(bob, "PEN");
    deposit(alice, alicePen, 1_000, "PEN").statusCode(201);

    transfer(alice, alicePen, bobPen, 1_001, "PEN")
        .statusCode(422)
        .body("code", equalTo("INSUFFICIENT_FUNDS"));
    transfer(alice, alicePen, alicePen, 100, "PEN")
        .statusCode(422)
        .body("code", equalTo("SAME_ACCOUNT"));
    transfer(alice, alicePen, aliceUsd, 100, "PEN")
        .statusCode(422)
        .body("code", equalTo("CURRENCY_MISMATCH"));
    transfer(alice, alicePen, UUID.randomUUID().toString(), 100, "PEN")
        .statusCode(404)
        .body("code", equalTo("ACCOUNT_NOT_FOUND"));
    // Bob no puede mover dinero de la cuenta de Alice: se responde como si no existiera.
    transfer(bob, alicePen, bobPen, 100, "PEN")
        .statusCode(404)
        .body("code", equalTo("ACCOUNT_NOT_FOUND"));
    transfer(alice, alicePen, bobPen, 0, "PEN")
        .statusCode(400)
        .body("code", equalTo("VALIDATION_FAILED"));

    // Ningún error movió dinero.
    as(alice).get("/api/v1/accounts/{id}", alicePen).then().body("balance", equalTo(1_000));
  }

  @Test
  void moneyMovingEndpointsRequireIdempotencyKey() {
    String token = newUserToken();
    String account = openAccount(token, "PEN");

    as(token)
        .body(Map.of("amount", 100, "currency", "PEN"))
        .post("/api/v1/accounts/{id}/deposits", account)
        .then()
        .statusCode(400)
        .contentType("application/problem+json")
        .body("code", equalTo("IDEMPOTENCY_KEY_REQUIRED"));
    as(token)
        .body(
            Map.of(
                "fromAccountId",
                account,
                "toAccountId",
                UUID.randomUUID().toString(),
                "amount",
                100,
                "currency",
                "PEN"))
        .post("/api/v1/transfers")
        .then()
        .statusCode(400)
        .body("code", equalTo("IDEMPOTENCY_KEY_REQUIRED"));
  }

  @Test
  void accountRules() {
    String alice = newUserToken();
    String bob = newUserToken();
    String alicePen = openAccount(alice, "PEN");

    as(alice)
        .body(Map.of("currency", "PEN"))
        .post("/api/v1/accounts")
        .then()
        .statusCode(409)
        .body("code", equalTo("ACCOUNT_ALREADY_EXISTS"));
    as(alice)
        .body(Map.of("currency", "EUR"))
        .post("/api/v1/accounts")
        .then()
        .statusCode(422)
        .body("code", equalTo("UNSUPPORTED_CURRENCY"));
    as(bob)
        .get("/api/v1/accounts/{id}", alicePen)
        .then()
        .statusCode(404)
        .body("code", equalTo("ACCOUNT_NOT_FOUND"));
    as(bob).get("/api/v1/accounts/{id}/transactions", alicePen).then().statusCode(404);
    as(alice)
        .get("/api/v1/accounts/not-a-uuid")
        .then()
        .statusCode(400)
        .body("code", equalTo("MALFORMED_REQUEST"));
    as(alice).get("/api/v1/accounts").then().statusCode(200).body("", hasSize(1));
    deposit(alice, alicePen, 100_000_001, "PEN")
        .statusCode(422)
        .body("code", equalTo("DEPOSIT_LIMIT_EXCEEDED"));
  }

  @SuppressWarnings("unchecked")
  private static List<Integer> amounts(Map<String, Object> page) {
    return ((List<Map<String, Object>>) page.get("items"))
        .stream().map(i -> (Integer) i.get("amount")).toList();
  }
}
