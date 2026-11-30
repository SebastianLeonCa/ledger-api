package com.sebastianleon.ledger.ledger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sebastianleon.ledger.common.money.Money;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class JournalEntryTest {

  private static final Instant NOW = Instant.parse("2027-01-15T10:00:00Z");
  private static final UUID A = UUID.randomUUID();
  private static final UUID B = UUID.randomUUID();

  @Test
  void balancedEntryCreatesOnePostingPerLine() {
    JournalEntry entry =
        JournalEntry.create(
            JournalEntryType.TRANSFER,
            "rent",
            UUID.randomUUID(),
            NOW,
            List.of(line(A, -500), line(B, 500)));

    assertThat(entry.postings()).hasSize(2);
    assertThat(entry.postings()).extracting(Posting::accountId).containsExactly(A, B);
    assertThat(entry.postings().stream().mapToLong(p -> p.amount().minorUnits()).sum()).isZero();
  }

  @Test
  void entriesWithMoreThanTwoBalancedLinesAreAllowed() {
    UUID c = UUID.randomUUID();
    JournalEntry entry =
        JournalEntry.create(
            JournalEntryType.TRANSFER,
            null,
            null,
            NOW,
            List.of(line(A, -500), line(B, 300), line(c, 200)));
    assertThat(entry.postings()).hasSize(3);
  }

  @Test
  void unbalancedEntryIsRejected() {
    assertThatThrownBy(() -> JournalEntry.validateBalanced(List.of(line(A, -500), line(B, 499))))
        .isInstanceOf(UnbalancedEntryException.class)
        .hasMessageContaining("sum to zero");
  }

  @Test
  void singleLineEntryIsRejected() {
    assertThatThrownBy(() -> JournalEntry.validateBalanced(List.of(line(A, 0))))
        .isInstanceOf(UnbalancedEntryException.class);
  }

  @Test
  void zeroPostingIsRejected() {
    assertThatThrownBy(() -> JournalEntry.validateBalanced(List.of(line(A, 0), line(B, 0))))
        .isInstanceOf(UnbalancedEntryException.class)
        .hasMessageContaining("zero");
  }

  @Test
  void mixedCurrenciesAreRejected() {
    List<PostingLine> lines =
        List.of(
            new PostingLine(A, Money.of(-500, "PEN")), new PostingLine(B, Money.of(500, "USD")));

    assertThatThrownBy(() -> JournalEntry.validateBalanced(lines))
        .isInstanceOf(UnbalancedEntryException.class);
  }

  private static PostingLine line(UUID account, long amount) {
    return new PostingLine(account, Money.of(amount, "PEN"));
  }
}
