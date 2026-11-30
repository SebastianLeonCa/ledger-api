package com.sebastianleon.ledger.ledger;

import static org.assertj.core.api.Assertions.assertThat;

import com.sebastianleon.ledger.TestcontainersConfig;
import com.sebastianleon.ledger.accounts.AccountService;
import com.sebastianleon.ledger.common.error.ApiException;
import com.sebastianleon.ledger.common.error.ErrorCode;
import com.sebastianleon.ledger.ledger.ReconciliationService.ReconciliationReport;
import com.sebastianleon.ledger.ledger.TransferService.TransferCommand;
import com.sebastianleon.ledger.ledger.TransferService.TransferResult;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.RepeatedTest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

/**
 * 200 transferencias en paralelo entre 10 cuentas, incluyendo pares en ambos sentidos (A→B y B→A a
 * la vez, el caso clásico de deadlock). Se repite 10 veces: criterio de aceptación del sprint 2.
 */
@SpringBootTest
@Import(TestcontainersConfig.class)
@ActiveProfiles("test")
class TransferConcurrencyIT {

  private static final Logger log = LoggerFactory.getLogger(TransferConcurrencyIT.class);

  private static final int ACCOUNTS = 10;
  private static final int TRANSFERS = 200;
  private static final int THREADS = 20;
  private static final long INITIAL_BALANCE = 100_000;

  @Autowired JdbcTemplate jdbc;
  @Autowired AccountService accountService;
  @Autowired DepositService depositService;
  @Autowired TransferService transferService;
  @Autowired ReconciliationService reconciliation;

  @RepeatedTest(10)
  void concurrentTransfersConserveMoneyWithoutDeadlocks() throws Exception {
    List<UUID> owners = new ArrayList<>();
    List<UUID> accounts = new ArrayList<>();
    for (int i = 0; i < ACCOUNTS; i++) {
      UUID owner = createUser();
      UUID account = accountService.open(owner, "PEN").id();
      depositService.deposit(owner, account, INITIAL_BALANCE, "PEN", "seed");
      owners.add(owner);
      accounts.add(account);
    }

    Queue<TransferResult> succeeded = new ConcurrentLinkedQueue<>();
    AtomicInteger insufficientFunds = new AtomicInteger();
    Queue<Throwable> unexpected = new ConcurrentLinkedQueue<>();
    CountDownLatch start = new CountDownLatch(1);
    CountDownLatch done = new CountDownLatch(TRANSFERS);
    ExecutorService pool = Executors.newFixedThreadPool(THREADS);

    for (int t = 0; t < TRANSFERS; t++) {
      ThreadLocalRandom random = ThreadLocalRandom.current();
      int from = random.nextInt(ACCOUNTS);
      int to = (from + 1 + random.nextInt(ACCOUNTS - 1)) % ACCOUNTS; // distinto de from
      long amount = 1 + random.nextInt(20_000);
      pool.submit(() -> {
        try {
          start.await(); // todos arrancan a la vez para maximizar la contención
          succeeded.add(
              transferService.transfer(
                  owners.get(from),
                  new TransferCommand(
                      accounts.get(from), accounts.get(to), amount, "PEN", "concurrency")));
        } catch (ApiException e) {
          if (e.errorCode() == ErrorCode.INSUFFICIENT_FUNDS) {
            insufficientFunds.incrementAndGet();
          } else {
            unexpected.add(e);
          }
        } catch (Throwable e) {
          unexpected.add(e); // un deadlock aparecería aquí como CannotAcquireLockException
        } finally {
          done.countDown();
        }
      });
    }
    start.countDown();
    assertThat(done.await(60, TimeUnit.SECONDS)).as("all transfers finished").isTrue();
    pool.shutdown();

    assertThat(unexpected).as("unexpected errors (deadlocks, lock failures)").isEmpty();
    assertThat(succeeded.size() + insufficientFunds.get()).isEqualTo(TRANSFERS);
    assertThat(succeeded).as("most transfers should succeed").hasSizeGreaterThan(TRANSFERS / 2);

    // El saldo final de cada cuenta es exactamente el esperado según las transferencias exitosas.
    Map<UUID, Long> expected = new HashMap<>();
    accounts.forEach(a -> expected.put(a, INITIAL_BALANCE));
    for (TransferResult r : succeeded) {
      expected.merge(r.fromAccountId(), -r.amount().minorUnits(), Long::sum);
      expected.merge(r.toAccountId(), r.amount().minorUnits(), Long::sum);
    }
    long total = 0;
    for (UUID account : accounts) {
      long balance =
          jdbc.queryForObject("select balance from accounts where id = ?", Long.class, account);
      assertThat(balance)
          .as("balance of " + account)
          .isEqualTo(expected.get(account))
          .isNotNegative();
      total += balance;
    }
    assertThat(total).as("money is conserved").isEqualTo(ACCOUNTS * INITIAL_BALANCE);

    ReconciliationReport report = reconciliation.reconcile();
    log.info(
        "Concurrency run: {} transfers on {} threads, {} succeeded, {} insufficient funds,"
            + " {} unexpected errors, {} reconciliation discrepancies",
        TRANSFERS,
        THREADS,
        succeeded.size(),
        insufficientFunds.get(),
        unexpected.size(),
        report.discrepancyCount());
    assertThat(report.discrepancyCount()).as("reconciliation discrepancies: " + report).isZero();
  }

  private UUID createUser() {
    return jdbc.queryForObject(
        "insert into users (email, password_hash) values (?, 'not-a-real-hash') returning id",
        UUID.class,
        "concurrency-" + UUID.randomUUID() + "@example.com");
  }
}
