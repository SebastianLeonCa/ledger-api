package com.sebastianleon.ledger.ledger;

import static com.sebastianleon.ledger.ledger.LedgerTestAccounts.userAccount;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.sebastianleon.ledger.accounts.Account;
import com.sebastianleon.ledger.accounts.AccountProperties;
import com.sebastianleon.ledger.accounts.AccountRepository;
import com.sebastianleon.ledger.accounts.AccountType;
import com.sebastianleon.ledger.accounts.SupportedCurrencies;
import com.sebastianleon.ledger.audit.AuditPublisher;
import com.sebastianleon.ledger.common.error.ApiException;
import com.sebastianleon.ledger.common.error.ErrorCode;
import com.sebastianleon.ledger.ledger.TransferService.TransferCommand;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.lang.reflect.Constructor;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Combinators;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import net.jqwik.api.constraints.IntRange;
import net.jqwik.api.lifecycle.BeforeTry;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * Property-based: jqwik genera cientos de secuencias aleatorias de depósitos y transferencias y
 * comprueba las invariantes del ledger después de CADA operación. Ejecuta el código real
 * (DepositService, TransferService, AccountLocker, JournalEntry, Account) sobre repositorios en
 * memoria, así que corre en milisegundos; el SQL real ya lo cubren los tests de integración.
 */
class LedgerPropertiesTest {

  private static final Set<ErrorCode> EXPECTED_REJECTIONS =
      Set.of(ErrorCode.INSUFFICIENT_FUNDS, ErrorCode.SAME_ACCOUNT);

  sealed interface Operation permits Deposit, Transfer {}

  record Deposit(int account, long amount) implements Operation {}

  record Transfer(int from, int to, long amount) implements Operation {}

  private Map<UUID, Account> accounts;
  private List<UUID> userAccounts;
  private Map<UUID, UUID> owners;
  private UUID systemAccount;
  private List<JournalEntry> entries;
  private DepositService deposits;
  private TransferService transfers;

  @Property(tries = 300)
  void moneyIsConservedAndBalancesNeverGoNegative(
      @ForAll @IntRange(min = 2, max = 6) int accountCount,
      @ForAll("operations") List<Operation> operations) {
    createAccounts(accountCount);

    int rejected = 0;
    for (Operation op : operations) {
      try {
        execute(op, accountCount);
      } catch (ApiException e) {
        // Rechazos de negocio esperables; cualquier otra excepción hace fallar la propiedad.
        assertThat(EXPECTED_REJECTIONS).contains(e.errorCode());
        rejected++;
      }
      assertInvariants();
    }
    assertThat(entries).hasSize(operations.size() - rejected);
  }

  @Provide
  Arbitrary<List<Operation>> operations() {
    Arbitrary<Integer> index = Arbitraries.integers().between(0, 5);
    Arbitrary<Long> amount = Arbitraries.longs().between(1, 50_000);
    Arbitrary<Operation> deposit = Combinators.combine(index, amount).as(Deposit::new);
    Arbitrary<Operation> transfer = Combinators.combine(index, index, amount).as(Transfer::new);
    // Más transferencias que depósitos: así también aparecen muchos "fondos insuficientes".
    return Arbitraries.frequencyOf(
            net.jqwik.api.Tuple.of(1, deposit), net.jqwik.api.Tuple.of(3, transfer))
        .list()
        .ofMinSize(1)
        .ofMaxSize(60);
  }

  private void execute(Operation op, int accountCount) {
    switch (op) {
      case Deposit d -> {
        UUID account = userAccounts.get(d.account() % accountCount);
        deposits.deposit(owners.get(account), account, d.amount(), "PEN", "property");
      }
      case Transfer t -> {
        UUID from = userAccounts.get(t.from() % accountCount);
        UUID to = userAccounts.get(t.to() % accountCount);
        transfers.transfer(
            owners.get(from), new TransferCommand(from, to, t.amount(), "PEN", "property"));
      }
    }
  }

  private void assertInvariants() {
    // 1. Doble entrada global: el dinero ni aparece ni desaparece.
    long total = accounts.values().stream().mapToLong(a -> a.balance().minorUnits()).sum();
    assertThat(total).as("sum of all balances").isZero();

    // 2. Ninguna cuenta de usuario negativa (SYSTEM_FUNDING sí puede).
    userAccounts.forEach(id ->
        assertThat(accounts.get(id).balance().minorUnits())
            .as("balance of %s", id)
            .isNotNegative());

    // 3. Cada asiento suma 0 y cada saldo es exactamente la suma de sus postings.
    Map<UUID, Long> postingSums = new HashMap<>();
    for (JournalEntry entry : entries) {
      long entrySum = 0;
      for (Posting p : entry.postings()) {
        entrySum += p.amount().minorUnits();
        postingSums.merge(p.accountId(), p.amount().minorUnits(), Long::sum);
      }
      assertThat(entrySum).as("entry %s", entry.type()).isZero();
    }
    accounts.forEach((id, account) ->
        assertThat(account.balance().minorUnits())
            .as("balance vs postings of %s", id)
            .isEqualTo(postingSums.getOrDefault(id, 0L)));
  }

  @BeforeTry
  void resetEntries() {
    entries = new ArrayList<>();
  }

  private void createAccounts(int count) {
    accounts = new LinkedHashMap<>();
    owners = new HashMap<>();
    userAccounts = new ArrayList<>();
    for (int i = 0; i < count; i++) {
      UUID id = UUID.randomUUID();
      UUID owner = UUID.randomUUID();
      accounts.put(id, userAccount(id, owner, "PEN", 0));
      owners.put(id, owner);
      userAccounts.add(id);
    }
    systemAccount = UUID.randomUUID();
    accounts.put(systemAccount, systemFunding(systemAccount));

    AccountRepository repository = mock(AccountRepository.class);
    when(repository.findByIdForUpdate(any()))
        .thenAnswer(inv -> Optional.ofNullable(accounts.get(inv.<UUID>getArgument(0))));
    when(repository.findIdByTypeAndCurrency(eq(AccountType.SYSTEM), eq("PEN")))
        .thenReturn(Optional.of(systemAccount));
    JournalEntryRepository journal = mock(JournalEntryRepository.class);
    when(journal.save(any()))
        .thenAnswer(inv -> {
          JournalEntry entry = inv.getArgument(0);
          entries.add(entry);
          return entry;
        });

    AccountLocker locker = new AccountLocker(repository);
    SupportedCurrencies currencies = new SupportedCurrencies(new AccountProperties(List.of("PEN")));
    AuditPublisher audit = mock(AuditPublisher.class);
    Clock clock = Clock.fixed(Instant.parse("2027-01-15T10:00:00Z"), ZoneOffset.UTC);
    deposits =
        new DepositService(
            repository,
            locker,
            journal,
            currencies,
            new DepositProperties(100_000_000),
            audit,
            clock);
    transfers =
        new TransferService(
            locker,
            journal,
            currencies,
            audit,
            new TransferMetrics(new SimpleMeterRegistry()),
            clock);
  }

  /** La cuenta de sistema solo la crea la migración; aquí la armamos por reflexión. */
  private static Account systemFunding(UUID id) {
    try {
      Constructor<Account> constructor = Account.class.getDeclaredConstructor();
      constructor.setAccessible(true);
      Account account = constructor.newInstance();
      ReflectionTestUtils.setField(account, "id", id);
      ReflectionTestUtils.setField(account, "type", AccountType.SYSTEM);
      ReflectionTestUtils.setField(account, "currency", "PEN");
      ReflectionTestUtils.setField(
          account, "status", com.sebastianleon.ledger.accounts.AccountStatus.ACTIVE);
      return account;
    } catch (ReflectiveOperationException e) {
      throw new IllegalStateException(e);
    }
  }
}
