package com.sebastianleon.ledger.ledger;

import com.sebastianleon.ledger.accounts.Account;
import com.sebastianleon.ledger.accounts.AccountRepository;
import com.sebastianleon.ledger.accounts.AccountService;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Bloquea cuentas con SELECT ... FOR UPDATE siempre en orden ascendente de id. Si dos
 * transferencias A→B y B→A bloquearan en el orden en que llegan, cada una podría quedarse con una
 * cuenta esperando la otra (deadlock). Con un orden global único ese ciclo no puede formarse.
 */
@Component
class AccountLocker {

  private final AccountRepository accounts;

  AccountLocker(AccountRepository accounts) {
    this.accounts = accounts;
  }

  /** Exige una transacción abierta: el lock dura hasta su commit. */
  @Transactional(propagation = Propagation.MANDATORY)
  Map<UUID, Account> lockInIdOrder(Collection<UUID> accountIds) {
    List<UUID> ordered = accountIds.stream().distinct().sorted().toList();
    Map<UUID, Account> locked = new LinkedHashMap<>();
    for (UUID id : ordered) {
      locked.put(id, accounts.findByIdForUpdate(id).orElseThrow(AccountService::notFound));
    }
    return locked;
  }
}
