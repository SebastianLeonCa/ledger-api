package com.sebastianleon.ledger.ledger;

import com.sebastianleon.ledger.accounts.Account;
import com.sebastianleon.ledger.accounts.AccountRepository;
import com.sebastianleon.ledger.accounts.AccountService;
import com.sebastianleon.ledger.accounts.AccountType;
import com.sebastianleon.ledger.accounts.SupportedCurrencies;
import com.sebastianleon.ledger.audit.AuditAction;
import com.sebastianleon.ledger.audit.AuditPublisher;
import com.sebastianleon.ledger.common.error.ApiException;
import com.sebastianleon.ledger.common.error.ErrorCode;
import com.sebastianleon.ledger.common.money.Money;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Depósito simulado: el dinero sale de la cuenta SYSTEM_FUNDING de la moneda. */
@Service
public class DepositService {

  private final AccountRepository accounts;
  private final AccountLocker locker;
  private final JournalEntryRepository entries;
  private final SupportedCurrencies currencies;
  private final DepositProperties props;
  private final AuditPublisher audit;
  private final Clock clock;

  DepositService(
      AccountRepository accounts,
      AccountLocker locker,
      JournalEntryRepository entries,
      SupportedCurrencies currencies,
      DepositProperties props,
      AuditPublisher audit,
      Clock clock) {
    this.accounts = accounts;
    this.locker = locker;
    this.entries = entries;
    this.currencies = currencies;
    this.props = props;
    this.audit = audit;
    this.clock = clock;
  }

  @Transactional
  public DepositResult deposit(
      UUID userId, UUID accountId, long minorUnits, String currencyCode, String description) {
    Money amount = new Money(minorUnits, currencies.require(currencyCode));
    if (!amount.isPositive()) {
      throw new ApiException(ErrorCode.VALIDATION_FAILED, "Amount must be positive");
    }
    if (amount.minorUnits() > props.maxAmount()) {
      throw new ApiException(
          ErrorCode.DEPOSIT_LIMIT_EXCEEDED,
          "Maximum deposit is " + new Money(props.maxAmount(), amount.currency()));
    }

    UUID systemAccountId =
        accounts
            .findIdByTypeAndCurrency(AccountType.SYSTEM, amount.currency().getCurrencyCode())
            .orElseThrow(
                () -> new IllegalStateException("Missing SYSTEM_FUNDING for " + amount.currency()));
    Map<UUID, Account> locked = locker.lockInIdOrder(List.of(systemAccountId, accountId));
    Account system = locked.get(systemAccountId);
    Account target = locked.get(accountId);

    if (!target.isOwnedBy(userId)) {
      throw AccountService.notFound();
    }
    if (!target.isActive()) {
      throw new ApiException(ErrorCode.ACCOUNT_INACTIVE, "Account must be active");
    }
    if (!target.currency().equals(amount.currency())) {
      throw new ApiException(
          ErrorCode.CURRENCY_MISMATCH, "Account currency is " + target.currency());
    }

    Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
    JournalEntry entry =
        entries.save(
            JournalEntry.create(
                JournalEntryType.DEPOSIT,
                description == null ? "Simulated deposit" : description,
                userId,
                now,
                List.of(
                    new PostingLine(system.id(), amount.negate()),
                    new PostingLine(target.id(), amount))));
    system.applyPosting(amount.negate());
    target.applyPosting(amount);

    audit.publish(
        AuditAction.DEPOSIT_COMPLETED,
        userId,
        entry.id(),
        Map.of(
            "accountId", target.id().toString(),
            "amount", amount.minorUnits(),
            "currency", amount.currency().getCurrencyCode()));
    return new DepositResult(entry.id(), target.id(), amount, target.balance(), now);
  }

  public record DepositResult(
      UUID journalEntryId, UUID accountId, Money amount, Money balanceAfter, Instant createdAt) {}
}
