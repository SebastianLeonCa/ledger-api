package com.sebastianleon.ledger.security.hmac;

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

/** Integración servidor a servidor que firma sus requests con HMAC y actúa como su dueño. */
@Entity
@Table(name = "api_clients")
public class ApiClient {

  @Id
  @GeneratedValue(strategy = GenerationType.UUID)
  private UUID id;

  @Column(name = "key_id", nullable = false, updatable = false)
  private String keyId;

  @Column(name = "secret_ciphertext", nullable = false, updatable = false)
  private byte[] secretCiphertext;

  @Column(name = "owner_id", nullable = false, updatable = false)
  private UUID ownerId;

  @Column(nullable = false, updatable = false)
  private String name;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false)
  private ApiClientStatus status;

  @Column(name = "created_at", nullable = false, updatable = false)
  private Instant createdAt;

  @Column(name = "revoked_at")
  private Instant revokedAt;

  protected ApiClient() {} // requerido por JPA

  ApiClient(String keyId, byte[] secretCiphertext, UUID ownerId, String name, Instant createdAt) {
    this.keyId = keyId;
    this.secretCiphertext = secretCiphertext;
    this.ownerId = ownerId;
    this.name = name;
    this.status = ApiClientStatus.ACTIVE;
    this.createdAt = createdAt;
  }

  public UUID id() {
    return id;
  }

  public String keyId() {
    return keyId;
  }

  byte[] secretCiphertext() {
    return secretCiphertext;
  }

  public UUID ownerId() {
    return ownerId;
  }

  public String name() {
    return name;
  }

  public ApiClientStatus status() {
    return status;
  }

  public Instant createdAt() {
    return createdAt;
  }

  public Instant revokedAt() {
    return revokedAt;
  }

  void revoke(Instant now) {
    if (status == ApiClientStatus.ACTIVE) {
      status = ApiClientStatus.REVOKED;
      revokedAt = now;
    }
  }
}
