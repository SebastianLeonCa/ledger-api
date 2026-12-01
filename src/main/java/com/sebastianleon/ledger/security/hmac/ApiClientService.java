package com.sebastianleon.ledger.security.hmac;

import com.sebastianleon.ledger.audit.AuditAction;
import com.sebastianleon.ledger.audit.AuditPublisher;
import com.sebastianleon.ledger.common.error.ApiException;
import com.sebastianleon.ledger.common.error.ErrorCode;
import com.sebastianleon.ledger.security.hmac.dto.ApiClientResponse;
import com.sebastianleon.ledger.security.hmac.dto.CreatedApiClientResponse;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ApiClientService {

  private static final SecureRandom RANDOM = new SecureRandom();

  private final ApiClientRepository clients;
  private final SecretCipher cipher;
  private final Clock clock;

  private final AuditPublisher audit;

  public ApiClientService(
      ApiClientRepository clients, SecretCipher cipher, AuditPublisher audit, Clock clock) {
    this.clients = clients;
    this.cipher = cipher;
    this.audit = audit;
    this.clock = clock;
  }

  /** El secreto en texto plano solo existe en esta respuesta; después no se puede recuperar. */
  @Transactional
  public CreatedApiClientResponse create(UUID ownerId, String name) {
    String keyId = "ak_" + randomToken(16);
    String secret = randomToken(32);
    byte[] ciphertext = cipher.encrypt(secret.getBytes(StandardCharsets.UTF_8), keyId);
    Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
    ApiClient saved = clients.save(new ApiClient(keyId, ciphertext, ownerId, name, now));
    audit.publish(AuditAction.API_CLIENT_CREATED, ownerId, saved.id(), Map.of("keyId", keyId));
    return new CreatedApiClientResponse(saved.id(), keyId, secret, name, now);
  }

  @Transactional(readOnly = true)
  public List<ApiClientResponse> list(UUID ownerId) {
    return clients.findByOwnerIdOrderByCreatedAtAsc(ownerId).stream()
        .map(ApiClientResponse::from)
        .toList();
  }

  @Transactional
  public void revoke(UUID ownerId, UUID clientId) {
    ApiClient client =
        clients
            .findById(clientId)
            .filter(c -> c.ownerId().equals(ownerId))
            .orElseThrow(
                () -> new ApiException(ErrorCode.API_CLIENT_NOT_FOUND, "API client not found"));
    client.revoke(clock.instant().truncatedTo(ChronoUnit.MICROS));
    audit.publish(
        AuditAction.API_CLIENT_REVOKED, ownerId, clientId, Map.of("keyId", client.keyId()));
  }

  /** Para el filtro HMAC: dueño y secreto descifrado de un cliente activo. */
  @Transactional(readOnly = true)
  public Optional<ResolvedClient> resolveActive(String keyId) {
    return clients
        .findByKeyIdAndStatus(keyId, ApiClientStatus.ACTIVE)
        .map(c -> new ResolvedClient(c.ownerId(), cipher.decrypt(c.secretCiphertext(), keyId)));
  }

  private static String randomToken(int bytes) {
    byte[] buffer = new byte[bytes];
    RANDOM.nextBytes(buffer);
    return Base64.getUrlEncoder().withoutPadding().encodeToString(buffer);
  }

  public record ResolvedClient(UUID ownerId, byte[] secret) {}
}
