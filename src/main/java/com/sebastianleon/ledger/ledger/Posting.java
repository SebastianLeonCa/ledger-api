package com.sebastianleon.ledger.ledger;

import com.sebastianleon.ledger.common.money.Money;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Currency;
import java.util.UUID;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** Un movimiento en una cuenta: positivo = crédito, negativo = débito. Inmutable. */
@Entity
@Immutable
@Table(name = "postings")
public class Posting {

  @Id
  @GeneratedValue(strategy = GenerationType.UUID)
  private UUID id;

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "journal_entry_id", nullable = false, updatable = false)
  private JournalEntry journalEntry;

  @Column(name = "account_id", nullable = false, updatable = false)
  private UUID accountId;

  @Column(nullable = false, updatable = false)
  private long amount;

  @JdbcTypeCode(SqlTypes.CHAR)
  @Column(nullable = false, updatable = false, length = 3)
  private String currency;

  @Column(name = "created_at", nullable = false, updatable = false)
  private Instant createdAt;

  protected Posting() {} // requerido por JPA

  Posting(JournalEntry journalEntry, UUID accountId, Money amount, Instant createdAt) {
    this.journalEntry = journalEntry;
    this.accountId = accountId;
    this.amount = amount.minorUnits();
    this.currency = amount.currency().getCurrencyCode();
    this.createdAt = createdAt;
  }

  public UUID id() {
    return id;
  }

  public UUID accountId() {
    return accountId;
  }

  public Money amount() {
    return new Money(amount, Currency.getInstance(currency));
  }

  public Instant createdAt() {
    return createdAt;
  }
}
