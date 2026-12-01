package com.sebastianleon.ledger.security.idempotency;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sebastianleon.ledger.common.error.ApiException;
import com.sebastianleon.ledger.common.error.ErrorCode;
import com.sebastianleon.ledger.common.error.Problems;
import com.sebastianleon.ledger.security.idempotency.IdempotencyRepository.StoredKey;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.EnumSet;
import java.util.HexFormat;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Ejecuta una operación como máximo una vez por (usuario, Idempotency-Key).
 *
 * <ol>
 *   <li>Reserva la key en su propia transacción (commit inmediato, así los requests paralelos la
 *       ven ocupada).
 *   <li>En UNA transacción: bloquea su reserva, ejecuta la operación y guarda la respuesta. Si algo
 *       falla, se revierten juntas: nunca queda una transferencia hecha con la key "en progreso".
 *   <li>Un reintento con la misma key recibe la respuesta guardada, sin re-ejecutar.
 * </ol>
 */
@Service
public class IdempotencyService {

  public static final String REPLAYED_HEADER = "Idempotent-Replayed";

  private static final Logger log = LoggerFactory.getLogger(IdempotencyService.class);

  /**
   * Errores que NO se guardan: dependen de algo que el cliente corrige en el reintento (p. ej.
   * mandar el código TOTP). Si los guardáramos, reintentar con la misma key y el código correcto
   * devolvería el 403 guardado para siempre.
   */
  private static final Set<ErrorCode> NOT_STORED = EnumSet.of(ErrorCode.STEP_UP_REQUIRED);

  private final IdempotencyRepository repository;
  private final ObjectMapper objectMapper;
  private final TransactionTemplate tx;
  private final IdempotencyProperties props;
  private final Clock clock;

  public IdempotencyService(
      IdempotencyRepository repository,
      ObjectMapper objectMapper,
      PlatformTransactionManager transactionManager,
      IdempotencyProperties props,
      Clock clock) {
    this.repository = repository;
    this.objectMapper = objectMapper;
    this.tx = new TransactionTemplate(transactionManager);
    this.tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    this.props = props;
    this.clock = clock;
  }

  /** Huella del request: si la misma key llega con otro método, ruta o body, es un error. */
  public String fingerprint(String method, String path, Object body) {
    try {
      String canonical = method + "\n" + path + "\n" + objectMapper.writeValueAsString(body);
      byte[] digest =
          MessageDigest.getInstance("SHA-256").digest(canonical.getBytes(StandardCharsets.UTF_8));
      return HexFormat.of().formatHex(digest);
    } catch (JsonProcessingException | NoSuchAlgorithmException e) {
      throw new IllegalStateException("Could not fingerprint request", e);
    }
  }

  public ResponseEntity<String> execute(
      UUID userId,
      IdempotencyKey key,
      String requestHash,
      HttpStatus successStatus,
      Supplier<?> operation) {
    UUID claimToken = UUID.randomUUID();
    Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
    boolean claimed =
        Boolean.TRUE.equals(
            tx.execute(s ->
                repository.tryClaim(
                    userId,
                    key.value(),
                    requestHash,
                    claimToken,
                    now,
                    now.plus(props.lease()),
                    now.plus(props.ttl()))));
    if (!claimed) {
      return replayOrReject(userId, key, requestHash);
    }

    try {
      String body =
          tx.execute(s -> {
            if (!repository.lockOwnClaim(userId, key.value(), claimToken)) {
              throw new ClaimLostException();
            }
            Object result = operation.get();
            return complete(userId, key, claimToken, successStatus.value(), result);
          });
      return response(successStatus.value(), body, false);
    } catch (ClaimLostException e) {
      // Nuestro lease venció y otro reintento tomó la key: él ejecuta, nosotros no.
      throw inProgress();
    } catch (ApiException e) {
      if (NOT_STORED.contains(e.errorCode())) {
        tx.executeWithoutResult(s -> repository.release(userId, key.value(), claimToken));
        throw e;
      }
      // Error de negocio: la operación ya se revirtió. Guardamos el error para repetirlo igual.
      ProblemDetail problem = Problems.of(e.errorCode(), e.getMessage());
      try {
        String body =
            tx.execute(s -> complete(userId, key, claimToken, problem.getStatus(), problem));
        return response(problem.getStatus(), body, false);
      } catch (ClaimLostException lost) {
        throw inProgress();
      }
    } catch (RuntimeException e) {
      // Error inesperado (5xx): liberamos la key para que el cliente pueda reintentar.
      tx.executeWithoutResult(s -> repository.release(userId, key.value(), claimToken));
      throw e;
    }
  }

  /** Limpieza de keys vencidas; no es necesaria para la corrección (tryClaim ya las reemplaza). */
  @Scheduled(fixedDelayString = "PT1H", initialDelayString = "PT1M")
  void deleteExpired() {
    int deleted = repository.deleteExpired(clock.instant());
    if (deleted > 0) {
      log.info("Deleted {} expired idempotency keys", deleted);
    }
  }

  private ResponseEntity<String> replayOrReject(
      UUID userId, IdempotencyKey key, String requestHash) {
    // Si no hay fila, la reserva se liberó justo ahora tras un 5xx: el cliente puede reintentar.
    StoredKey stored =
        tx.execute(s -> repository.find(userId, key.value())).orElseThrow(this::inProgress);
    if (!stored.requestHash().equals(requestHash)) {
      throw new ApiException(
          ErrorCode.IDEMPOTENCY_KEY_REUSED,
          "This Idempotency-Key was already used with a different request");
    }
    if (!stored.completed()) {
      throw inProgress();
    }
    return response(stored.responseStatus(), stored.body(), true);
  }

  private String complete(
      UUID userId, IdempotencyKey key, UUID claimToken, int status, Object responseBody) {
    try {
      String json = objectMapper.writeValueAsString(responseBody);
      return repository
          .complete(userId, key.value(), claimToken, status, json)
          .orElseThrow(ClaimLostException::new);
    } catch (JsonProcessingException e) {
      throw new IllegalStateException("Could not serialize response", e);
    }
  }

  private static ResponseEntity<String> response(int status, String body, boolean replayed) {
    MediaType type =
        status >= 400 ? MediaType.APPLICATION_PROBLEM_JSON : MediaType.APPLICATION_JSON;
    return ResponseEntity.status(status)
        .contentType(type)
        .header(REPLAYED_HEADER, String.valueOf(replayed))
        .body(body);
  }

  private ApiException inProgress() {
    return new ApiException(
        ErrorCode.REQUEST_IN_PROGRESS, "A request with this Idempotency-Key is still in progress");
  }

  /** Interna: otro request tomó nuestra reserva. Nunca llega al cliente como tal. */
  private static final class ClaimLostException extends RuntimeException {
    ClaimLostException() {
      super(null, null, false, false);
    }
  }
}
