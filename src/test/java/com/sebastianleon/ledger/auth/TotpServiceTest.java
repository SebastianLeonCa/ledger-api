package com.sebastianleon.ledger.auth;

import static org.assertj.core.api.Assertions.assertThat;

import com.sebastianleon.ledger.MutableClock;
import java.time.Duration;
import java.time.Instant;
import java.util.OptionalLong;
import org.junit.jupiter.api.Test;

class TotpServiceTest {

  // 2027-01-15T10:00:00Z = intervalo 59948640 exacto (múltiplo de 30 s)
  private static final Instant T0 = Instant.parse("2027-01-15T10:00:00Z");
  private static final long STEP = T0.getEpochSecond() / 30;

  private final MutableClock clock = new MutableClock(T0);
  private final TotpService totp = new TotpService(clock);
  private final String secret = totp.newSecret();

  @Test
  void rfc6238ReferenceVector() {
    // RFC 6238, apéndice B: secreto ASCII "12345678901234567890" (base32 abajo), T = 59 s → paso 1.
    // El vector de 8 dígitos es 94287082; con 6 dígitos son los últimos 6: 287082.
    assertThat(totp.codeAt("GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ", 1)).isEqualTo("287082");
  }

  @Test
  void acceptsTheCurrentCodeAndReturnsItsStep() {
    assertThat(totp.matchingStep(secret, totp.codeAt(secret, STEP), null)).hasValue(STEP);
  }

  @Test
  void acceptsOneStepOfClockDriftEachWay() {
    assertThat(totp.matchingStep(secret, totp.codeAt(secret, STEP - 1), null)).hasValue(STEP - 1);
    assertThat(totp.matchingStep(secret, totp.codeAt(secret, STEP + 1), null)).hasValue(STEP + 1);
  }

  @Test
  void rejectsCodesTwoStepsAway() {
    assertThat(totp.matchingStep(secret, totp.codeAt(secret, STEP - 2), null)).isEmpty();
    assertThat(totp.matchingStep(secret, totp.codeAt(secret, STEP + 2), null)).isEmpty();
  }

  @Test
  void rejectsCodesOfAlreadyUsedSteps() {
    String code = totp.codeAt(secret, STEP);
    OptionalLong used = totp.matchingStep(secret, code, null);

    assertThat(totp.matchingStep(secret, code, used.getAsLong())).isEmpty();
    // Un código de un intervalo anterior al usado tampoco sirve, aunque esté en la ventana.
    assertThat(totp.matchingStep(secret, totp.codeAt(secret, STEP - 1), STEP)).isEmpty();
    // El siguiente intervalo sí.
    assertThat(totp.matchingStep(secret, totp.codeAt(secret, STEP + 1), STEP)).hasValue(STEP + 1);
  }

  @Test
  void codeExpiresWhenTheClockMoves() {
    String code = totp.codeAt(secret, STEP);
    clock.advance(Duration.ofSeconds(90)); // 3 intervalos después

    assertThat(totp.matchingStep(secret, code, null)).isEmpty();
  }

  @Test
  void rejectsMalformedCodes() {
    assertThat(totp.matchingStep(secret, null, null)).isEmpty();
    assertThat(totp.matchingStep(secret, "12345", null)).isEmpty();
    assertThat(totp.matchingStep(secret, "12345a", null)).isEmpty();
  }

  @Test
  void otpauthUriContainsIssuerAndSecret() {
    String uri = totp.otpauthUri("ana@example.com", secret);

    assertThat(uri)
        .startsWith("otpauth://totp/")
        .contains("secret=" + secret)
        .contains("issuer=ledger-api");
    assertThat(totp.qrCodeDataUri("ana@example.com", secret)).startsWith("data:image/png;base64,");
  }
}
