package com.sebastianleon.ledger.security.hmac;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import javax.crypto.KeyGenerator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class SecretCipherTest {

  private static final byte[] SECRET = "super-secret-hmac-key".getBytes(StandardCharsets.UTF_8);

  private SecretCipher cipher;

  @BeforeEach
  void setUp() throws Exception {
    KeyGenerator generator = KeyGenerator.getInstance("AES");
    generator.init(256);
    cipher = new SecretCipher(generator.generateKey());
  }

  @Test
  void roundTrips() {
    byte[] encrypted = cipher.encrypt(SECRET, "ak_123");

    assertThat(cipher.decrypt(encrypted, "ak_123")).isEqualTo(SECRET);
    assertThat(new String(encrypted, StandardCharsets.ISO_8859_1)).doesNotContain("super-secret");
  }

  @Test
  void sameSecretEncryptsDifferentlyEachTime() {
    // IV aleatorio: dos cifrados del mismo texto no se pueden correlacionar.
    assertThat(cipher.encrypt(SECRET, "ak_123")).isNotEqualTo(cipher.encrypt(SECRET, "ak_123"));
  }

  @Test
  void tamperedCiphertextIsRejected() {
    byte[] encrypted = cipher.encrypt(SECRET, "ak_123");
    encrypted[encrypted.length - 1] ^= 0x01;

    assertThatThrownBy(() -> cipher.decrypt(encrypted, "ak_123"))
        .isInstanceOf(IllegalStateException.class);
  }

  @Test
  void ciphertextIsBoundToItsKeyId() {
    byte[] encrypted = cipher.encrypt(SECRET, "ak_123");

    assertThatThrownBy(() -> cipher.decrypt(encrypted, "ak_other"))
        .isInstanceOf(IllegalStateException.class);
  }

  @Test
  void rejectsKeysThatAreNot32Bytes() {
    String shortKey = Base64.getEncoder().encodeToString(new byte[16]);
    HmacProperties props = new HmacProperties(shortKey, false, null, null);

    assertThatThrownBy(() -> new SecretCipher(props)).hasMessageContaining("32 bytes");
  }

  @Test
  void requiresKeyUnlessEphemeralIsAllowed() {
    assertThatThrownBy(() -> new SecretCipher(new HmacProperties(null, false, null, null)))
        .hasMessageContaining("HMAC_SECRET_ENCRYPTION_KEY");
  }
}
