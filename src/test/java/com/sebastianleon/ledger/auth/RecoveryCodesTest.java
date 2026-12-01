package com.sebastianleon.ledger.auth;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashSet;
import java.util.List;
import org.junit.jupiter.api.Test;

class RecoveryCodesTest {

  @Test
  void generatesTenDistinctFormattedCodes() {
    List<String> codes = RecoveryCodes.generate();

    assertThat(codes).hasSize(10);
    assertThat(new HashSet<>(codes)).hasSize(10);
    assertThat(codes).allMatch(c -> c.matches("[A-Z2-7]{4}-[A-Z2-7]{4}-[A-Z2-7]{4}-[A-Z2-7]{4}"));
  }

  @Test
  void hashIgnoresCaseSpacesAndDashes() {
    String code = RecoveryCodes.generate().getFirst();
    String typedSloppily = " " + code.toLowerCase().replace("-", " ") + " ";

    assertThat(RecoveryCodes.hash(typedSloppily)).isEqualTo(RecoveryCodes.hash(code));
    assertThat(RecoveryCodes.hash(code)).matches("[0-9a-f]{64}");
  }
}
