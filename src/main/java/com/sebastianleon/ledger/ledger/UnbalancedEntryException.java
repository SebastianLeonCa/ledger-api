package com.sebastianleon.ledger.ledger;

/** Error de programación: se intentó crear un asiento que no cumple la doble entrada. */
public class UnbalancedEntryException extends IllegalStateException {

  public UnbalancedEntryException(String message) {
    super(message);
  }
}
