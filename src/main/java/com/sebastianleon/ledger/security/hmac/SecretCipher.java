package com.sebastianleon.ledger.security.hmac;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * AES-256-GCM: cifra y además autentica (si alguien altera el ciphertext, descifrar falla). Formato
 * guardado: IV (12 bytes aleatorios, distinto cada vez) || ciphertext || tag (16 bytes).
 *
 * <p>El "associated data" (AAD) es el key_id del cliente: el ciphertext queda atado a esa fila, así
 * que copiar el secreto cifrado de un cliente a otro no sirve.
 */
@Component
public class SecretCipher {

  private static final Logger log = LoggerFactory.getLogger(SecretCipher.class);
  private static final String TRANSFORMATION = "AES/GCM/NoPadding";
  private static final int IV_BYTES = 12;
  private static final int TAG_BITS = 128;
  private static final int KEY_BYTES = 32;
  private static final SecureRandom RANDOM = new SecureRandom();

  private final SecretKey key;

  @Autowired // hay dos constructores: este es el de Spring; el otro es para tests
  public SecretCipher(HmacProperties props) {
    this(loadKey(props));
  }

  SecretCipher(SecretKey key) {
    this.key = key;
  }

  public byte[] encrypt(byte[] plaintext, String associatedData) {
    byte[] iv = new byte[IV_BYTES];
    RANDOM.nextBytes(iv);
    try {
      Cipher cipher = Cipher.getInstance(TRANSFORMATION);
      cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, iv));
      cipher.updateAAD(associatedData.getBytes(StandardCharsets.UTF_8));
      byte[] ciphertext = cipher.doFinal(plaintext);
      return ByteBuffer.allocate(IV_BYTES + ciphertext.length).put(iv).put(ciphertext).array();
    } catch (GeneralSecurityException e) {
      throw new IllegalStateException("Encryption failed", e);
    }
  }

  public byte[] decrypt(byte[] stored, String associatedData) {
    if (stored.length <= IV_BYTES) {
      throw new IllegalArgumentException("Ciphertext too short");
    }
    try {
      Cipher cipher = Cipher.getInstance(TRANSFORMATION);
      cipher.init(
          Cipher.DECRYPT_MODE,
          key,
          new GCMParameterSpec(TAG_BITS, Arrays.copyOfRange(stored, 0, IV_BYTES)));
      cipher.updateAAD(associatedData.getBytes(StandardCharsets.UTF_8));
      return cipher.doFinal(stored, IV_BYTES, stored.length - IV_BYTES);
    } catch (GeneralSecurityException e) {
      // AEADBadTagException: ciphertext alterado, AAD distinto o clave incorrecta.
      throw new IllegalStateException("Decryption failed", e);
    }
  }

  private static SecretKey loadKey(HmacProperties props) {
    if (StringUtils.hasText(props.encryptionKey())) {
      byte[] raw = Base64.getDecoder().decode(props.encryptionKey().trim());
      if (raw.length != KEY_BYTES) {
        throw new IllegalStateException("HMAC_SECRET_ENCRYPTION_KEY must be 32 bytes in Base64");
      }
      return new SecretKeySpec(raw, "AES");
    }
    if (!props.allowEphemeralEncryptionKey()) {
      throw new IllegalStateException(
          "HMAC_SECRET_ENCRYPTION_KEY must be set (run scripts/generate-dev-keys.sh for local)");
    }
    log.warn("HMAC encryption key not configured: generating an ephemeral one (tests only)");
    try {
      KeyGenerator generator = KeyGenerator.getInstance("AES");
      generator.init(KEY_BYTES * 8);
      return generator.generateKey();
    } catch (GeneralSecurityException e) {
      throw new IllegalStateException(e);
    }
  }
}
