package com.sebastianleon.ledger.accounts;

/**
 * USER = cuenta de un cliente; SYSTEM = cuenta interna (SYSTEM_FUNDING) que puede quedar negativa.
 */
public enum AccountType {
  USER,
  SYSTEM
}
