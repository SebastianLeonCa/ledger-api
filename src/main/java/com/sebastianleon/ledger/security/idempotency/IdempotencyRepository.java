package com.sebastianleon.ledger.security.idempotency;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** SQL explícito: ON CONFLICT y FOR UPDATE son el corazón del mecanismo y conviene verlos. */
@Repository
class IdempotencyRepository {

  private final JdbcTemplate jdbc;

  IdempotencyRepository(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  /**
   * Intenta reservar la key de forma atómica. Inserta una fila nueva o, si ya existe, solo la
   * reemplaza cuando venció o cuando es una reserva abandonada del mismo request. Devuelve true si
   * la reserva es nuestra. Si dos requests llegan a la vez, Postgres serializa el INSERT por la PK:
   * solo uno gana.
   */
  boolean tryClaim(
      UUID userId,
      String key,
      String requestHash,
      UUID claimToken,
      Instant now,
      Instant lockedUntil,
      Instant expiresAt) {
    int rows =
        jdbc.update(
            """
            INSERT INTO idempotency_keys
                (user_id, idempotency_key, request_hash, status, claim_token,
                 locked_until, created_at, expires_at)
            VALUES (?, ?, ?, 'IN_PROGRESS', ?, ?, ?, ?)
            ON CONFLICT (user_id, idempotency_key) DO UPDATE
                SET request_hash = EXCLUDED.request_hash,
                    status = 'IN_PROGRESS',
                    response_status = NULL,
                    response_body = NULL,
                    claim_token = EXCLUDED.claim_token,
                    locked_until = EXCLUDED.locked_until,
                    created_at = EXCLUDED.created_at,
                    expires_at = EXCLUDED.expires_at
                WHERE idempotency_keys.expires_at <= EXCLUDED.created_at
                   OR (idempotency_keys.status = 'IN_PROGRESS'
                       AND idempotency_keys.locked_until <= EXCLUDED.created_at
                       AND idempotency_keys.request_hash = EXCLUDED.request_hash)
            """,
            userId,
            key,
            requestHash,
            claimToken,
            utc(lockedUntil),
            utc(now),
            utc(expiresAt));
    return rows == 1;
  }

  Optional<StoredKey> find(UUID userId, String key) {
    List<StoredKey> rows =
        jdbc.query(
            "SELECT request_hash, status, response_status, response_body::text AS body"
                + " FROM idempotency_keys WHERE user_id = ? AND idempotency_key = ?",
            (rs, i) ->
                new StoredKey(
                    rs.getString("request_hash"),
                    "COMPLETED".equals(rs.getString("status")),
                    rs.getInt("response_status"),
                    rs.getString("body")),
            userId,
            key);
    return rows.stream().findFirst();
  }

  /**
   * SELECT ... FOR UPDATE de nuestra propia reserva, al inicio de la transacción de negocio. Si
   * otro request ya la tomó (venció nuestro lease), no ejecutamos nada. Y mientras tenemos el lock,
   * nadie puede tomarla.
   */
  boolean lockOwnClaim(UUID userId, String key, UUID claimToken) {
    return !jdbc.queryForList(
            "SELECT 1 FROM idempotency_keys WHERE user_id = ? AND idempotency_key = ?"
                + " AND claim_token = ? AND status = 'IN_PROGRESS' FOR UPDATE",
            Integer.class,
            userId,
            key,
            claimToken)
        .isEmpty();
  }

  /**
   * Guarda la respuesta y devuelve el body tal como quedó en JSONB, para responder igual siempre.
   */
  Optional<String> complete(
      UUID userId, String key, UUID claimToken, int responseStatus, String responseJson) {
    return jdbc
        .queryForList(
            """
            UPDATE idempotency_keys
               SET status = 'COMPLETED', response_status = ?, response_body = CAST(? AS jsonb)
             WHERE user_id = ? AND idempotency_key = ? AND claim_token = ? AND status = 'IN_PROGRESS'
            RETURNING response_body::text
            """,
            String.class,
            responseStatus,
            responseJson,
            userId,
            key,
            claimToken)
        .stream()
        .findFirst();
  }

  void release(UUID userId, String key, UUID claimToken) {
    jdbc.update(
        "DELETE FROM idempotency_keys WHERE user_id = ? AND idempotency_key = ? AND claim_token = ?",
        userId,
        key,
        claimToken);
  }

  int deleteExpired(Instant now) {
    return jdbc.update("DELETE FROM idempotency_keys WHERE expires_at <= ?", utc(now));
  }

  private static OffsetDateTime utc(Instant instant) {
    return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
  }

  record StoredKey(String requestHash, boolean completed, int responseStatus, String body) {}
}
