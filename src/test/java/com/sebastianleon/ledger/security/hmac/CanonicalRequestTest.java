package com.sebastianleon.ledger.security.hmac;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class CanonicalRequestTest {

  private static final byte[] SECRET = "test-secret".getBytes(StandardCharsets.UTF_8);
  private static final byte[] BODY = "{\"amount\":100}".getBytes(StandardCharsets.UTF_8);

  /** Vector calculado con openssl, igual que lo hace scripts/sign-request.sh (no con Java). */
  private static final String OPENSSL_SIGNATURE = "Mp0wZAapmpmLpi7larxSor3sr07CEh7IhZFQAR4DlfQ=";

  private static String canonical(byte[] body) {
    return CanonicalRequest.build(
        "post",
        "/api/v1/transfers",
        "a=1&b=2",
        "1767225600",
        "0123456789abcdef0123456789abcdef",
        body);
  }

  @Test
  void canonicalFormatIsStable() {
    assertThat(canonical(BODY))
        .isEqualTo(
            "POST\n/api/v1/transfers\na=1&b=2\n1767225600\n0123456789abcdef0123456789abcdef\n"
                + "4d4bbe59c6aad22442cde199a6a8a5f034405fcd78fb5a81c24ef249de1c45f1");
  }

  @Test
  void signatureMatchesOpensslVector() {
    assertThat(CanonicalRequest.sign(SECRET, canonical(BODY))).isEqualTo(OPENSSL_SIGNATURE);
    assertThat(CanonicalRequest.verify(SECRET, canonical(BODY), OPENSSL_SIGNATURE)).isTrue();
  }

  @Test
  void changingOneByteOfTheBodyInvalidatesTheSignature() {
    byte[] tampered = "{\"amount\":900}".getBytes(StandardCharsets.UTF_8);

    assertThat(CanonicalRequest.verify(SECRET, canonical(tampered), OPENSSL_SIGNATURE)).isFalse();
  }

  @Test
  void wrongSecretOrGarbageSignatureIsRejected() {
    byte[] otherSecret = "other-secret".getBytes(StandardCharsets.UTF_8);

    assertThat(CanonicalRequest.verify(otherSecret, canonical(BODY), OPENSSL_SIGNATURE)).isFalse();
    assertThat(CanonicalRequest.verify(SECRET, canonical(BODY), "not base64 !!")).isFalse();
    assertThat(CanonicalRequest.verify(SECRET, canonical(BODY), "")).isFalse();
  }

  @Test
  void emptyBodyAndQueryAreCanonicalized() {
    String canonical = CanonicalRequest.build("GET", "/api/v1/me", null, "1", "n", new byte[0]);

    assertThat(canonical)
        .isEqualTo(
            "GET\n/api/v1/me\n\n1\nn\n"
                + "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855");
  }
}
