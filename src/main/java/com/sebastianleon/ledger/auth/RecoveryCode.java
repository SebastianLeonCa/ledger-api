package com.sebastianleon.ledger.auth;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/** Código de recuperación de un solo uso. Solo guardamos su hash. */
@Entity
@Table(name = "recovery_codes")
class RecoveryCode {

  @Id
  @GeneratedValue(strategy = GenerationType.UUID)
  private UUID id;

  @Column(name = "user_id", nullable = false, updatable = false)
  private UUID userId;

  @Column(name = "code_hash", nullable = false, updatable = false)
  private String codeHash;

  @Column(name = "used_at")
  private Instant usedAt;

  @Column(name = "created_at", nullable = false, updatable = false)
  private Instant createdAt;

  protected RecoveryCode() {} // requerido por JPA

  RecoveryCode(UUID userId, String codeHash, Instant createdAt) {
    this.userId = userId;
    this.codeHash = codeHash;
    this.createdAt = createdAt;
  }

  void markUsed(Instant now) {
    usedAt = now;
  }
}
