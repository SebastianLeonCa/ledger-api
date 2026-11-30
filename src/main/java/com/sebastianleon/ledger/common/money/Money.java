package com.sebastianleon.ledger.common.money;

import java.math.BigDecimal;
import java.util.Currency;
import java.util.Objects;

/**
 * Dinero como entero de unidades mínimas (céntimos) + moneda ISO 4217. Nunca double: 0.1 + 0.2 !=
 * 0.3 en coma flotante. Las operaciones usan {@code Math.*Exact} para fallar en vez de desbordar en
 * silencio.
 */
public record Money(long minorUnits, Currency currency) {

  public Money {
    Objects.requireNonNull(currency, "currency");
  }

  public static Money of(long minorUnits, String currencyCode) {
    return new Money(minorUnits, Currency.getInstance(currencyCode));
  }

  public static Money zero(Currency currency) {
    return new Money(0, currency);
  }

  public Money plus(Money other) {
    requireSameCurrency(other);
    return new Money(Math.addExact(minorUnits, other.minorUnits), currency);
  }

  public Money minus(Money other) {
    requireSameCurrency(other);
    return new Money(Math.subtractExact(minorUnits, other.minorUnits), currency);
  }

  public Money negate() {
    return new Money(Math.negateExact(minorUnits), currency);
  }

  public boolean isPositive() {
    return minorUnits > 0;
  }

  public boolean isNegative() {
    return minorUnits < 0;
  }

  public boolean isZero() {
    return minorUnits == 0;
  }

  public boolean isLessThan(Money other) {
    requireSameCurrency(other);
    return minorUnits < other.minorUnits;
  }

  private void requireSameCurrency(Money other) {
    if (!currency.equals(other.currency)) {
      throw new CurrencyMismatchException(currency, other.currency);
    }
  }

  /** Solo para mostrar (logs, mensajes): "PEN 10.50". BigDecimal nunca se usa para calcular. */
  @Override
  public String toString() {
    return currency.getCurrencyCode()
        + " "
        + BigDecimal.valueOf(minorUnits, Math.max(currency.getDefaultFractionDigits(), 0))
            .toPlainString();
  }
}
