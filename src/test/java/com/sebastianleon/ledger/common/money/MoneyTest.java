package com.sebastianleon.ledger.common.money;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class MoneyTest {

  @Test
  void addsAndSubtractsInMinorUnits() {
    Money a = Money.of(1050, "PEN");
    Money b = Money.of(250, "PEN");

    assertThat(a.plus(b)).isEqualTo(Money.of(1300, "PEN"));
    assertThat(a.minus(b)).isEqualTo(Money.of(800, "PEN"));
    assertThat(b.minus(a).isNegative()).isTrue();
    assertThat(a.negate()).isEqualTo(Money.of(-1050, "PEN"));
  }

  @Test
  void mixingCurrenciesFails() {
    Money pen = Money.of(100, "PEN");
    Money usd = Money.of(100, "USD");

    assertThatThrownBy(() -> pen.plus(usd)).isInstanceOf(CurrencyMismatchException.class);
    assertThatThrownBy(() -> pen.minus(usd)).isInstanceOf(CurrencyMismatchException.class);
    assertThatThrownBy(() -> pen.isLessThan(usd)).isInstanceOf(CurrencyMismatchException.class);
  }

  @Test
  void overflowFailsInsteadOfWrappingAround() {
    Money max = Money.of(Long.MAX_VALUE, "PEN");

    assertThatThrownBy(() -> max.plus(Money.of(1, "PEN"))).isInstanceOf(ArithmeticException.class);
    assertThatThrownBy(() -> Money.of(Long.MIN_VALUE, "PEN").negate())
        .isInstanceOf(ArithmeticException.class);
  }

  @Test
  void comparesAndClassifiesSign() {
    assertThat(Money.of(1, "PEN").isPositive()).isTrue();
    assertThat(Money.of(0, "PEN").isZero()).isTrue();
    assertThat(Money.of(99, "PEN").isLessThan(Money.of(100, "PEN"))).isTrue();
    assertThat(Money.of(100, "PEN").isLessThan(Money.of(100, "PEN"))).isFalse();
  }

  @Test
  void requiresCurrency() {
    assertThatThrownBy(() -> new Money(1, null)).isInstanceOf(NullPointerException.class);
  }

  @Test
  void toStringUsesCurrencyDecimals() {
    assertThat(Money.of(1050, "PEN")).hasToString("PEN 10.50");
    assertThat(Money.of(-5, "USD")).hasToString("USD -0.05");
  }
}
