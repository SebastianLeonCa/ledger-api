package com.sebastianleon.ledger.accounts;

import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface AccountRepository extends JpaRepository<Account, UUID> {

  List<Account> findByUserIdOrderByCreatedAtAsc(UUID userId);

  boolean existsByUserIdAndCurrency(UUID userId, String currency);

  /** SELECT ... FOR UPDATE: la fila queda bloqueada hasta el commit de la transacción actual. */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select a from Account a where a.id = :id")
  Optional<Account> findByIdForUpdate(UUID id);

  /** Lectura sin lock: solo para conocer el id y poder bloquear en orden después. */
  @Query("select a.id from Account a where a.type = :type and a.currency = :currency")
  Optional<UUID> findIdByTypeAndCurrency(AccountType type, String currency);
}
