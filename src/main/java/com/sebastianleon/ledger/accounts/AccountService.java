package com.sebastianleon.ledger.accounts;

import com.sebastianleon.ledger.accounts.dto.AccountResponse;
import com.sebastianleon.ledger.common.error.ApiException;
import com.sebastianleon.ledger.common.error.ErrorCode;
import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.Currency;
import java.util.List;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AccountService {

  private final AccountRepository accounts;
  private final SupportedCurrencies currencies;
  private final Clock clock;

  public AccountService(AccountRepository accounts, SupportedCurrencies currencies, Clock clock) {
    this.accounts = accounts;
    this.currencies = currencies;
    this.clock = clock;
  }

  @Transactional
  public AccountResponse open(UUID userId, String currencyCode) {
    Currency currency = currencies.require(currencyCode);
    if (accounts.existsByUserIdAndCurrency(userId, currency.getCurrencyCode())) {
      throw alreadyExists(currency);
    }
    try {
      Account account =
          accounts.saveAndFlush(
              Account.openFor(userId, currency, clock.instant().truncatedTo(ChronoUnit.MICROS)));
      return AccountResponse.from(account);
    } catch (DataIntegrityViolationException e) {
      // Dos requests simultáneos: el índice único de la base decide.
      throw alreadyExists(currency);
    }
  }

  @Transactional(readOnly = true)
  public List<AccountResponse> list(UUID userId) {
    return accounts.findByUserIdOrderByCreatedAtAsc(userId).stream()
        .map(AccountResponse::from)
        .toList();
  }

  /** Una cuenta ajena se responde igual que una inexistente, para no confirmar que existe. */
  @Transactional(readOnly = true)
  public AccountResponse get(UUID userId, UUID accountId) {
    return accounts
        .findById(accountId)
        .filter(a -> a.isOwnedBy(userId))
        .map(AccountResponse::from)
        .orElseThrow(AccountService::notFound);
  }

  public static ApiException notFound() {
    return new ApiException(ErrorCode.ACCOUNT_NOT_FOUND, "Account not found");
  }

  private static ApiException alreadyExists(Currency currency) {
    return new ApiException(
        ErrorCode.ACCOUNT_ALREADY_EXISTS,
        "You already have an account in " + currency.getCurrencyCode());
  }
}
