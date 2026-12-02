package com.sebastianleon.ledger.ledger;

import static com.sebastianleon.ledger.ledger.LedgerTestAccounts.userAccount;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.sebastianleon.ledger.accounts.Account;
import com.sebastianleon.ledger.accounts.AccountProperties;
import com.sebastianleon.ledger.accounts.SupportedCurrencies;
import com.sebastianleon.ledger.audit.AuditPublisher;
import com.sebastianleon.ledger.common.error.ApiException;
import com.sebastianleon.ledger.common.error.ErrorCode;
import com.sebastianleon.ledger.common.money.Money;
import com.sebastianleon.ledger.ledger.TransferService.TransferCommand;
import com.sebastianleon.ledger.ledger.TransferService.TransferResult;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class TransferServiceTest {

  private static final Instant NOW = Instant.parse("2027-01-15T10:00:00Z");
  private static final UUID OWNER = UUID.randomUUID();
  private static final UUID OTHER_USER = UUID.randomUUID();
  private static final UUID FROM = UUID.randomUUID();
  private static final UUID TO = UUID.randomUUID();

  @Mock AccountLocker locker;
  @Mock JournalEntryRepository entries;
  @Mock AuditPublisher audit;

  private TransferService service;

  @BeforeEach
  void setUp() {
    service =
        new TransferService(
            locker,
            entries,
            new SupportedCurrencies(new AccountProperties(List.of("PEN", "USD"))),
            audit,
            new TransferMetrics(new SimpleMeterRegistry()),
            Clock.fixed(NOW, ZoneOffset.UTC));
  }

  @Test
  void successfulTransferCreatesBalancedEntryAndUpdatesBalances() {
    Account source = userAccount(FROM, OWNER, "PEN", 10_000);
    Account destination = userAccount(TO, OTHER_USER, "PEN", 500);
    lock(source, destination);
    when(entries.save(any())).thenAnswer(inv -> inv.getArgument(0));

    TransferResult result = service.transfer(OWNER, command(2_500, "PEN"));

    assertThat(source.balance()).isEqualTo(Money.of(7_500, "PEN"));
    assertThat(destination.balance()).isEqualTo(Money.of(3_000, "PEN"));
    assertThat(result.fromBalanceAfter()).isEqualTo(Money.of(7_500, "PEN"));

    ArgumentCaptor<JournalEntry> saved = ArgumentCaptor.forClass(JournalEntry.class);
    verify(entries).save(saved.capture());
    assertThat(saved.getValue().type()).isEqualTo(JournalEntryType.TRANSFER);
    assertThat(saved.getValue().postings())
        .extracting(p -> p.accountId(), p -> p.amount().minorUnits())
        .containsExactly(
            org.assertj.core.groups.Tuple.tuple(FROM, -2_500L),
            org.assertj.core.groups.Tuple.tuple(TO, 2_500L));
  }

  @Test
  void transferOfTheExactBalanceIsAllowed() {
    Account source = userAccount(FROM, OWNER, "PEN", 1_000);
    lock(source, userAccount(TO, OTHER_USER, "PEN", 0));
    when(entries.save(any())).thenAnswer(inv -> inv.getArgument(0));

    service.transfer(OWNER, command(1_000, "PEN"));

    assertThat(source.balance().isZero()).isTrue();
  }

  @Test
  void sameAccountIsRejectedBeforeLocking() {
    assertError(
        () -> service.transfer(OWNER, new TransferCommand(FROM, FROM, 100, "PEN", null)),
        ErrorCode.SAME_ACCOUNT);
    verifyNoInteractions(locker, entries);
  }

  @Test
  void insufficientFundsLeavesBalancesUntouched() {
    Account source = userAccount(FROM, OWNER, "PEN", 999);
    Account destination = userAccount(TO, OTHER_USER, "PEN", 0);
    lock(source, destination);

    assertError(() -> service.transfer(OWNER, command(1_000, "PEN")), ErrorCode.INSUFFICIENT_FUNDS);
    assertThat(source.balance().minorUnits()).isEqualTo(999);
    assertThat(destination.balance().minorUnits()).isZero();
    verify(entries, never()).save(any());
  }

  @Test
  void onlyTheOwnerOfTheSourceCanTransfer() {
    lock(userAccount(FROM, OWNER, "PEN", 10_000), userAccount(TO, OTHER_USER, "PEN", 0));

    assertError(
        () -> service.transfer(OTHER_USER, command(100, "PEN")), ErrorCode.ACCOUNT_NOT_FOUND);
    verify(entries, never()).save(any());
  }

  @Test
  void accountsInDifferentCurrenciesAreRejected() {
    lock(userAccount(FROM, OWNER, "PEN", 10_000), userAccount(TO, OTHER_USER, "USD", 0));

    assertError(() -> service.transfer(OWNER, command(100, "PEN")), ErrorCode.CURRENCY_MISMATCH);
  }

  @Test
  void requestCurrencyMustMatchTheAccounts() {
    lock(userAccount(FROM, OWNER, "PEN", 10_000), userAccount(TO, OTHER_USER, "PEN", 0));

    assertError(() -> service.transfer(OWNER, command(100, "USD")), ErrorCode.CURRENCY_MISMATCH);
  }

  @Test
  void unsupportedCurrencyIsRejectedBeforeLocking() {
    assertError(() -> service.transfer(OWNER, command(100, "EUR")), ErrorCode.UNSUPPORTED_CURRENCY);
    verifyNoInteractions(locker);
  }

  private void lock(Account source, Account destination) {
    when(locker.lockInIdOrder(List.of(FROM, TO)))
        .thenReturn(Map.of(source.id(), source, destination.id(), destination));
  }

  private static TransferCommand command(long amount, String currency) {
    return new TransferCommand(FROM, TO, amount, currency, "test");
  }

  private static void assertError(ThrowingCallable call, ErrorCode expected) {
    assertThatThrownBy(call)
        .isInstanceOf(ApiException.class)
        .extracting(e -> ((ApiException) e).errorCode())
        .isEqualTo(expected);
  }
}
