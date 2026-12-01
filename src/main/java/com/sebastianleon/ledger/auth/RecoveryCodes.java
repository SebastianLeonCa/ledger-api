package com.sebastianleon.ledger.auth;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.stream.IntStream;
import org.apache.commons.codec.binary.Base32;

/**
 * Recovery codes: 10 bytes aleatorios (80 bits) en base32 → 16 caracteres, mostrados como
 * XXXX-XXXX-XXXX-XXXX. Con 80 bits de entropía basta SHA-256 (como con los refresh tokens): no se
 * pueden adivinar por fuerza bruta y verificar no requiere 10 BCrypt.
 */
final class RecoveryCodes {

  static final int COUNT = 10;
  private static final int BYTES = 10;
  private static final SecureRandom RANDOM = new SecureRandom();
  private static final Base32 BASE32 = new Base32();

  private RecoveryCodes() {}

  static List<String> generate() {
    return IntStream.range(0, COUNT).mapToObj(i -> generateOne()).toList();
  }

  /** Acepta minúsculas, espacios y guiones: el usuario puede tipearlo como quiera. */
  static String hash(String code) {
    String normalized = code.toUpperCase(Locale.ROOT).replaceAll("[^A-Z2-7]", "");
    try {
      byte[] digest =
          MessageDigest.getInstance("SHA-256").digest(normalized.getBytes(StandardCharsets.UTF_8));
      return HexFormat.of().formatHex(digest);
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }

  private static String generateOne() {
    byte[] bytes = new byte[BYTES];
    RANDOM.nextBytes(bytes);
    String raw = BASE32.encodeAsString(bytes); // 16 caracteres exactos, sin padding
    return String.join(
        "-", raw.substring(0, 4), raw.substring(4, 8), raw.substring(8, 12), raw.substring(12));
  }
}
