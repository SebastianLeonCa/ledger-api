package com.sebastianleon.ledger.auth;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

interface UserRepository extends JpaRepository<User, UUID> {

  boolean existsByEmail(String email);

  /**
   * SELECT ... FOR UPDATE: dos logins fallidos simultáneos no pueden perder un incremento del
   * contador de intentos.
   */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select u from User u where u.email = :email")
  Optional<User> findByEmailForUpdate(String email);

  /**
   * SELECT ... FOR UPDATE al verificar un código TOTP: dos requests simultáneos con el mismo código
   * se ejecutan en fila, y el segundo ve el intervalo ya usado.
   */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select u from User u where u.id = :id")
  Optional<User> findByIdForUpdate(UUID id);
}
