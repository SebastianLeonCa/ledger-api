package com.sebastianleon.ledger.security.hmac;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Locale;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * El string que se firma. Cliente y servidor lo arman igual, byte por byte:
 *
 * <pre>
 * METHOD\nPATH\nQUERY\nTIMESTAMP\nNONCE\nSHA256_HEX(body)
 * </pre>
 *
 * PATH y QUERY van tal cual se envían (sin decodificar); QUERY vacío si no hay.
 */
public final class CanonicalRequest {

  private static final String HMAC = "HmacSHA256";

  private CanonicalRequest() {}

  public static String build(
      String method, String path, String query, String timestamp, String nonce, byte[] body) {
    return String.join(
        "\n",
        method.toUpperCase(Locale.ROOT),
        path,
        query == null ? "" : query,
        timestamp,
        nonce,
        sha256Hex(body));
  }

  /** Firma en Base64. La clave HMAC son los bytes UTF-8 del secreto del cliente. */
  public static String sign(byte[] secret, String canonical) {
    return Base64.getEncoder().encodeToString(hmac(secret, canonical));
  }

  /**
   * Comparación en tiempo constante: {@code MessageDigest.isEqual} recorre todos los bytes aunque
   * difiera el primero, así el tiempo de respuesta no revela cuántos bytes acertó un atacante.
   */
  public static boolean verify(byte[] secret, String canonical, String providedBase64) {
    byte[] provided;
    try {
      provided = Base64.getDecoder().decode(providedBase64);
    } catch (IllegalArgumentException e) {
      return false;
    }
    return MessageDigest.isEqual(hmac(secret, canonical), provided);
  }

  static String sha256Hex(byte[] body) {
    try {
      return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(body));
    } catch (GeneralSecurityException e) {
      throw new IllegalStateException(e);
    }
  }

  private static byte[] hmac(byte[] secret, String canonical) {
    try {
      Mac mac = Mac.getInstance(HMAC);
      mac.init(new SecretKeySpec(secret, HMAC));
      return mac.doFinal(canonical.getBytes(StandardCharsets.UTF_8));
    } catch (GeneralSecurityException e) {
      throw new IllegalStateException(e);
    }
  }
}
