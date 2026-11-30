package com.sebastianleon.ledger.ledger;

import com.sebastianleon.ledger.common.money.Money;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Currency;
import java.util.List;
import java.util.UUID;
import org.hibernate.annotations.Immutable;

/**
 * Un asiento contable: un grupo de postings que suman exactamente 0. Es inmutable
 * ({@code @Immutable} hace que Hibernate nunca emita UPDATE); las correcciones son asientos de
 * reversa.
 */
@Entity
@Immutable
@Table(name = "journal_entries")
public class JournalEntry {

  @Id
  @GeneratedValue(strategy = GenerationType.UUID)
  private UUID id;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, updatable = false)
  private JournalEntryType type;

  @Column(updatable = false)
  private String description;

  @Column(name = "created_at", nullable = false, updatable = false)
  private Instant createdAt;

  @Column(name = "created_by", updatable = false)
  private UUID createdBy;

  @OneToMany(mappedBy = "journalEntry", cascade = CascadeType.PERSIST)
  private List<Posting> postings = new ArrayList<>();

  protected JournalEntry() {} // requerido por JPA

  /** Única forma de crear un asiento: valida la doble entrada antes de que exista el objeto. */
  public static JournalEntry create(
      JournalEntryType type,
      String description,
      UUID createdBy,
      Instant now,
      List<PostingLine> lines) {
    validateBalanced(lines);
    JournalEntry entry = new JournalEntry();
    entry.type = type;
    entry.description = description;
    entry.createdBy = createdBy;
    entry.createdAt = now;
    for (PostingLine line : lines) {
      entry.postings.add(new Posting(entry, line.accountId(), line.amount(), now));
    }
    return entry;
  }

  /** Al menos 2 líneas, ninguna en 0, todas en la misma moneda y que sumen exactamente 0. */
  static void validateBalanced(List<PostingLine> lines) {
    if (lines == null || lines.size() < 2) {
      throw new UnbalancedEntryException("A journal entry needs at least two postings");
    }
    Currency currency = lines.getFirst().amount().currency();
    Money sum = Money.zero(currency);
    for (PostingLine line : lines) {
      if (line.amount().isZero()) {
        throw new UnbalancedEntryException("Postings cannot be zero");
      }
      if (!line.amount().currency().equals(currency)) {
        throw new UnbalancedEntryException("All postings of an entry must share the currency");
      }
      sum = sum.plus(line.amount());
    }
    if (!sum.isZero()) {
      throw new UnbalancedEntryException("Postings must sum to zero but sum to " + sum);
    }
  }

  public UUID id() {
    return id;
  }

  public JournalEntryType type() {
    return type;
  }

  public String description() {
    return description;
  }

  public Instant createdAt() {
    return createdAt;
  }

  public UUID createdBy() {
    return createdBy;
  }

  public List<Posting> postings() {
    return List.copyOf(postings);
  }
}
