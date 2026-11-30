package com.sebastianleon.ledger.security;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.NoSuchAlgorithmException;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Clock;
import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.converter.RsaKeyConverters;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.util.StringUtils;

/** Beans para firmar (RS256 con la clave privada) y validar (con la pública) los access tokens. */
@Configuration
public class JwtConfig {

  private static final Logger log = LoggerFactory.getLogger(JwtConfig.class);

  @Bean
  RSAKey jwtSigningKey(JwtProperties props) {
    KeyPair keyPair = loadOrGenerate(props);
    try {
      return new RSAKey.Builder((RSAPublicKey) keyPair.getPublic())
          .privateKey((RSAPrivateKey) keyPair.getPrivate())
          .keyIDFromThumbprint()
          .build();
    } catch (JOSEException e) {
      throw new IllegalStateException("Could not build JWT signing key", e);
    }
  }

  @Bean
  JwtEncoder jwtEncoder(RSAKey jwtSigningKey) {
    return new NimbusJwtEncoder(new ImmutableJWKSet<>(new JWKSet(jwtSigningKey)));
  }

  @Bean
  JwtDecoder jwtDecoder(RSAKey jwtSigningKey, JwtProperties props, Clock clock)
      throws JOSEException {
    NimbusJwtDecoder decoder =
        NimbusJwtDecoder.withPublicKey(jwtSigningKey.toRSAPublicKey())
            .signatureAlgorithm(SignatureAlgorithm.RS256)
            .build();
    // Tolerancia de 30 s por diferencias de reloj entre servidores; usa el mismo Clock que la app.
    JwtTimestampValidator timestamps = new JwtTimestampValidator(Duration.ofSeconds(30));
    timestamps.setClock(clock);
    decoder.setJwtValidator(
        new DelegatingOAuth2TokenValidator<>(timestamps, new JwtIssuerValidator(props.issuer())));
    return decoder;
  }

  private static KeyPair loadOrGenerate(JwtProperties props) {
    if (StringUtils.hasText(props.publicKey()) && StringUtils.hasText(props.privateKey())) {
      RSAPublicKey publicKey = RsaKeyConverters.x509().convert(pem(props.publicKey()));
      RSAPrivateKey privateKey = RsaKeyConverters.pkcs8().convert(pem(props.privateKey()));
      return new KeyPair(publicKey, privateKey);
    }
    if (!props.allowEphemeralKeys()) {
      throw new IllegalStateException(
          "JWT_PUBLIC_KEY and JWT_PRIVATE_KEY must be set (PEM, X.509 and PKCS#8)");
    }
    log.warn("JWT keys not configured: generating an ephemeral RSA key pair (local/test only)");
    try {
      KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
      generator.initialize(2048);
      return generator.generateKeyPair();
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }

  private static ByteArrayInputStream pem(String value) {
    // Permite PEM con saltos de línea reales o escritos como "\n" en la variable de entorno.
    return new ByteArrayInputStream(value.replace("\\n", "\n").getBytes(StandardCharsets.UTF_8));
  }
}
