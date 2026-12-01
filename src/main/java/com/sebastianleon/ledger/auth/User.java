package com.sebastianleon.ledger.auth;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/** Entidad JPA. Nunca sale del paquete auth: hacia afuera se expone {@code UserResponse}. */
@Entity
@Table(name = "users")
public class User {

  @Id
  @GeneratedValue(strategy = GenerationType.UUID)
  private UUID id;

  @Column(nullable = false)
  private String email;

  @Column(name = "password_hash", nullable = false)
  private String passwordHash;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false)
  private UserStatus status;

  @Column(name = "failed_login_count", nullable = false)
  private int failedLoginCount;

  @Column(name = "failed_login_window_start")
  private Instant failedLoginWindowStart;

  @Column(name = "lockout_count", nullable = false)
  private int lockoutCount;

  @Column(name = "locked_until")
  private Instant lockedUntil;

  @Column(name = "created_at", nullable = false, updatable = false)
  private Instant createdAt;

  @Column(name = "totp_pending_secret_ciphertext")
  private byte[] totpPendingSecretCiphertext;

  @Column(name = "totp_secret_ciphertext")
  private byte[] totpSecretCiphertext;

  @Column(name = "totp_enabled_at")
  private Instant totpEnabledAt;

  @Column(name = "totp_last_used_step")
  private Long totpLastUsedStep;

  protected User() {} // requerido por JPA

  public User(String email, String passwordHash, Instant createdAt) {
    this.email = email;
    this.passwordHash = passwordHash;
    this.status = UserStatus.ACTIVE;
    this.createdAt = createdAt;
  }

  public UUID id() {
    return id;
  }

  public String email() {
    return email;
  }

  public String passwordHash() {
    return passwordHash;
  }

  public UserStatus status() {
    return status;
  }

  public int failedLoginCount() {
    return failedLoginCount;
  }

  public Instant failedLoginWindowStart() {
    return failedLoginWindowStart;
  }

  public int lockoutCount() {
    return lockoutCount;
  }

  public Instant lockedUntil() {
    return lockedUntil;
  }

  public Instant createdAt() {
    return createdAt;
  }

  public boolean twoFactorEnabled() {
    return totpEnabledAt != null;
  }

  byte[] totpSecretCiphertext() {
    return totpSecretCiphertext;
  }

  byte[] totpPendingSecretCiphertext() {
    return totpPendingSecretCiphertext;
  }

  Long totpLastUsedStep() {
    return totpLastUsedStep;
  }

  // Mutadores de 2FA: solo los usa TwoFactorService.

  void startTotpSetup(byte[] pendingSecretCiphertext) {
    totpPendingSecretCiphertext = pendingSecretCiphertext;
  }

  void enableTotp(Instant now, long usedStep) {
    totpSecretCiphertext = totpPendingSecretCiphertext;
    totpPendingSecretCiphertext = null;
    totpEnabledAt = now;
    totpLastUsedStep = usedStep;
  }

  void markTotpStepUsed(long step) {
    totpLastUsedStep = step;
  }

  void disableTotp() {
    totpSecretCiphertext = null;
    totpPendingSecretCiphertext = null;
    totpEnabledAt = null;
    totpLastUsedStep = null;
  }

  // Mutadores package-private: solo LoginLockoutPolicy cambia el estado de bloqueo.

  void startFailureWindow(Instant now) {
    failedLoginCount = 1;
    failedLoginWindowStart = now;
  }

  void incrementFailedLogins() {
    failedLoginCount++;
  }

  void lockUntil(Instant until) {
    lockedUntil = until;
    lockoutCount++;
    failedLoginCount = 0;
    failedLoginWindowStart = null;
  }

  void clearLoginFailures() {
    failedLoginCount = 0;
    failedLoginWindowStart = null;
    lockoutCount = 0;
    lockedUntil = null;
  }
}
