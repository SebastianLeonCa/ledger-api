package com.sebastianleon.ledger.common.money;

import java.util.Currency;

/** Error de programación: se intentó operar con dos monedas distintas. */
public class CurrencyMismatchException extends IllegalArgumentException {

  public CurrencyMismatchException(Currency left, Currency right) {
    super("Cannot combine " + left.getCurrencyCode() + " with " + right.getCurrencyCode());
  }
}
