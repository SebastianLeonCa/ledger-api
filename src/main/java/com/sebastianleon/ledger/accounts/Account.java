package com.sebastianleon.ledger.accounts;

import com.sebastianleon.ledger.common.money.Money;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.Currency;
import java.util.Objects;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "accounts")
public class Account {

  @Id
  @GeneratedValue(strategy = GenerationType.UUID)
  private UUID id;

  @Column(name = "user_id", updatable = false)
  private UUID userId;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, updatable = false)
  private AccountType type;

  @JdbcTypeCode(SqlTypes.CHAR) // la columna es CHAR(3), no VARCHAR
  @Column(nullable = false, updatable = false, length = 3)
  private String currency;

  @Column(nullable = false)
  private long balance;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false)
  private AccountStatus status;

  /**
   * Red de seguridad: el mecanismo principal es SELECT ... FOR UPDATE, pero si algún código
   * actualizara la cuenta sin lock, Hibernate detecta la escritura concurrente en vez de pisarla.
   */
  @Version
  @Column(nullable = false)
  private long version;

  @Column(name = "created_at", nullable = false, updatable = false)
  private Instant createdAt;

  protected Account() {} // requerido por JPA

  private Account(UUID userId, AccountType type, Currency currency, Instant createdAt) {
    this.userId = userId;
    this.type = type;
    this.currency = currency.getCurrencyCode();
    this.balance = 0;
    this.status = AccountStatus.ACTIVE;
    this.createdAt = createdAt;
  }

  public static Account openFor(UUID userId, Currency currency, Instant now) {
    return new Account(Objects.requireNonNull(userId), AccountType.USER, currency, now);
  }

  public UUID id() {
    return id;
  }

  public UUID userId() {
    return userId;
  }

  public AccountType type() {
    return type;
  }

  public Currency currency() {
    return Currency.getInstance(currency);
  }

  public Money balance() {
    return new Money(balance, currency());
  }

  public AccountStatus status() {
    return status;
  }

  public Instant createdAt() {
    return createdAt;
  }

  public boolean isOwnedBy(UUID candidateUserId) {
    return type == AccountType.USER && userId.equals(candidateUserId);
  }

  public boolean isUserAccount() {
    return type == AccountType.USER;
  }

  public boolean isActive() {
    return status == AccountStatus.ACTIVE;
  }

  /**
   * Aplica un posting al saldo. Solo lo llama el ledger, dentro de la transacción que crea el
   * posting y con la cuenta bloqueada. El CHECK de la base es la última línea de defensa.
   */
  public void applyPosting(Money amount) {
    Money newBalance = balance().plus(amount); // falla si la moneda no coincide
    if (type == AccountType.USER && newBalance.isNegative()) {
      throw new IllegalStateException("User account " + id + " would become negative");
    }
    this.balance = newBalance.minorUnits();
  }
}
