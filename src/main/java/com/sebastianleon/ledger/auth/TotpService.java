package com.sebastianleon.ledger.auth;

import dev.samstevens.totp.code.CodeGenerator;
import dev.samstevens.totp.code.DefaultCodeGenerator;
import dev.samstevens.totp.code.HashingAlgorithm;
import dev.samstevens.totp.exceptions.CodeGenerationException;
import dev.samstevens.totp.exceptions.QrGenerationException;
import dev.samstevens.totp.qr.QrData;
import dev.samstevens.totp.qr.ZxingPngQrGenerator;
import dev.samstevens.totp.secret.DefaultSecretGenerator;
import dev.samstevens.totp.secret.SecretGenerator;
import dev.samstevens.totp.util.Utils;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.util.OptionalLong;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * TOTP (RFC 6238): código = HMAC-SHA1(secreto, número de intervalo de 30 s), recortado a 6 dígitos.
 *
 * <p>La librería genera el secreto, el código de un intervalo y el QR. La ventana (±1 intervalo) y
 * el anti-reuso los controlamos aquí, porque necesitamos saber QUÉ intervalo coincidió para
 * guardarlo como "último usado". El {@link Clock} es inyectable para testear sin esperar.
 */
@Component
public class TotpService {

  static final int PERIOD_SECONDS = 30;
  static final int DIGITS = 6;
  static final String ISSUER = "ledger-api";

  /** Acepta el código anterior y el siguiente: tolera relojes de celular algo desfasados. */
  private static final int WINDOW = 1;

  private static final Pattern CODE_FORMAT = Pattern.compile("\\d{" + DIGITS + "}");

  private final CodeGenerator codes = new DefaultCodeGenerator(HashingAlgorithm.SHA1, DIGITS);
  private final SecretGenerator secrets = new DefaultSecretGenerator(32); // 32 base32 = 160 bits
  private final Clock clock;

  public TotpService(Clock clock) {
    this.clock = clock;
  }

  public String newSecret() {
    return secrets.generate();
  }

  /** URI que leen Google Authenticator, 1Password, etc. */
  public String otpauthUri(String account, String secret) {
    return qrData(account, secret).getUri();
  }

  public String qrCodeDataUri(String account, String secret) {
    ZxingPngQrGenerator generator = new ZxingPngQrGenerator();
    try {
      return Utils.getDataUriForImage(
          generator.generate(qrData(account, secret)), generator.getImageMimeType());
    } catch (QrGenerationException e) {
      throw new IllegalStateException("Could not generate QR code", e);
    }
  }

  /**
   * Devuelve el intervalo en el que el código es válido, o vacío si no coincide o si es de un
   * intervalo ya usado ({@code <= lastUsedStep}): así el mismo código no sirve dos veces.
   */
  public OptionalLong matchingStep(String secret, String code, Long lastUsedStep) {
    if (code == null || !CODE_FORMAT.matcher(code).matches()) {
      return OptionalLong.empty();
    }
    long current = currentStep();
    for (long step = current - WINDOW; step <= current + WINDOW; step++) {
      if (lastUsedStep != null && step <= lastUsedStep) {
        continue;
      }
      if (constantTimeEquals(codeAt(secret, step), code)) {
        return OptionalLong.of(step);
      }
    }
    return OptionalLong.empty();
  }

  long currentStep() {
    return Math.floorDiv(clock.instant().getEpochSecond(), PERIOD_SECONDS);
  }

  /** El código de un intervalo dado (público para que los tests generen códigos válidos). */
  public String codeAt(String secret, long step) {
    try {
      return codes.generate(secret, step);
    } catch (CodeGenerationException e) {
      throw new IllegalStateException("Could not generate TOTP code", e);
    }
  }

  private static QrData qrData(String account, String secret) {
    return new QrData.Builder()
        .label(account)
        .secret(secret)
        .issuer(ISSUER)
        .algorithm(HashingAlgorithm.SHA1)
        .digits(DIGITS)
        .period(PERIOD_SECONDS)
        .build();
  }

  private static boolean constantTimeEquals(String a, String b) {
    return MessageDigest.isEqual(
        a.getBytes(StandardCharsets.US_ASCII), b.getBytes(StandardCharsets.US_ASCII));
  }
}
