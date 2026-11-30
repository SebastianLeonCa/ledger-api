package com.sebastianleon.ledger.ledger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sebastianleon.ledger.common.error.ApiException;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class TransactionCursorTest {

  @Test
  void roundTripsThroughOpaqueString() {
    TransactionCursor cursor =
        new TransactionCursor(Instant.parse("2027-01-15T10:00:00.123456Z"), UUID.randomUUID());

    String encoded = cursor.encode();

    assertThat(encoded).matches("[A-Za-z0-9_-]+");
    assertThat(TransactionCursor.decode(encoded)).isEqualTo(cursor);
  }

  @ParameterizedTest
  @ValueSource(strings = {"", "not-base64!!", "aGVsbG8", "MjAyNy0wMS0xNXxub3QtYS11dWlk"})
  void invalidCursorsAreRejected(String encoded) {
    assertThatThrownBy(() -> TransactionCursor.decode(encoded)).isInstanceOf(ApiException.class);
  }
}
