package com.sebastianleon.ledger.ledger;

import com.sebastianleon.ledger.accounts.Account;
import com.sebastianleon.ledger.accounts.AccountService;
import com.sebastianleon.ledger.accounts.SupportedCurrencies;
import com.sebastianleon.ledger.audit.AuditAction;
import com.sebastianleon.ledger.audit.AuditPublisher;
import com.sebastianleon.ledger.common.error.ApiException;
import com.sebastianleon.ledger.common.error.ErrorCode;
import com.sebastianleon.ledger.common.money.Money;
import io.micrometer.core.instrument.Timer;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class TransferService {

  private final AccountLocker locker;
  private final JournalEntryRepository entries;
  private final SupportedCurrencies currencies;
  private final AuditPublisher audit;
  private final TransferMetrics metrics;
  private final Clock clock;

  TransferService(
      AccountLocker locker,
      JournalEntryRepository entries,
      SupportedCurrencies currencies,
      AuditPublisher audit,
      TransferMetrics metrics,
      Clock clock) {
    this.locker = locker;
    this.entries = entries;
    this.currencies = currencies;
    this.audit = audit;
    this.metrics = metrics;
    this.clock = clock;
  }

  /**
   * Todo en una transacción: bloquear ambas cuentas, validar, crear el asiento con dos postings y
   * actualizar los saldos. Si algo falla, el rollback deja todo como estaba.
   */
  @Transactional
  public TransferResult transfer(UUID userId, TransferCommand command) {
    Timer.Sample sample = Timer.start();
    try {
      TransferResult result = execute(userId, command);
      metrics.recordCompletedOnCommit();
      return result;
    } catch (ApiException e) {
      metrics.recordFailure(e.errorCode().name());
      throw e;
    } finally {
      sample.stop(metrics.duration());
    }
  }

  private TransferResult execute(UUID userId, TransferCommand command) {
    if (command.fromAccountId().equals(command.toAccountId())) {
      throw new ApiException(ErrorCode.SAME_ACCOUNT, "Source and destination must differ");
    }
    Money amount = new Money(command.amount(), currencies.require(command.currency()));
    if (!amount.isPositive()) {
      throw new ApiException(ErrorCode.VALIDATION_FAILED, "Amount must be positive");
    }

    Map<UUID, Account> locked =
        locker.lockInIdOrder(List.of(command.fromAccountId(), command.toAccountId()));
    Account source = locked.get(command.fromAccountId());
    Account destination = locked.get(command.toAccountId());

    // Solo el dueño puede mover dinero de la cuenta origen; el destino puede ser de cualquiera.
    if (!source.isOwnedBy(userId) || !destination.isUserAccount()) {
      throw AccountService.notFound();
    }
    if (!source.isActive() || !destination.isActive()) {
      throw new ApiException(ErrorCode.ACCOUNT_INACTIVE, "Both accounts must be active");
    }
    if (!source.currency().equals(amount.currency())
        || !destination.currency().equals(amount.currency())) {
      throw new ApiException(
          ErrorCode.CURRENCY_MISMATCH, "Both accounts must be in " + amount.currency());
    }
    // Se valida después del lock: leer el saldo antes permitiría que otra transferencia lo gaste.
    if (source.balance().isLessThan(amount)) {
      throw new ApiException(ErrorCode.INSUFFICIENT_FUNDS, "Insufficient funds");
    }

    Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
    JournalEntry entry =
        entries.save(
            JournalEntry.create(
                JournalEntryType.TRANSFER,
                command.description(),
                userId,
                now,
                List.of(
                    new PostingLine(source.id(), amount.negate()),
                    new PostingLine(destination.id(), amount))));
    source.applyPosting(amount.negate());
    destination.applyPosting(amount);

    Map<String, Object> details = new LinkedHashMap<>();
    details.put("fromAccountId", source.id().toString());
    details.put("toAccountId", destination.id().toString());
    details.put("amount", amount.minorUnits());
    details.put("currency", amount.currency().getCurrencyCode());
    audit.publish(AuditAction.TRANSFER_COMPLETED, userId, entry.id(), details);

    return new TransferResult(
        entry.id(), source.id(), destination.id(), amount, source.balance(), now);
  }

  public record TransferCommand(
      UUID fromAccountId, UUID toAccountId, long amount, String currency, String description) {}

  public record TransferResult(
      UUID journalEntryId,
      UUID fromAccountId,
      UUID toAccountId,
      Money amount,
      Money fromBalanceAfter,
      Instant createdAt) {}
}
