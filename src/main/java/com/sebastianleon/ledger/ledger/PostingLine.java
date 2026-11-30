package com.sebastianleon.ledger.ledger;

import com.sebastianleon.ledger.common.money.Money;
import java.util.UUID;

/** Una línea de un asiento antes de guardarse: a qué cuenta y cuánto (con signo). */
public record PostingLine(UUID accountId, Money amount) {}
