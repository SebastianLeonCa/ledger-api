package com.sebastianleon.ledger.ledger;

import com.sebastianleon.ledger.common.pagination.TimeCursor;
import com.sebastianleon.ledger.ledger.dto.TransactionResponse;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * SQL explícito para el historial: la comparación de filas {@code (created_at, id) < (?, ?)} es la
 * forma eficiente de paginar por cursor y JPQL no la soporta. Usa el índice (account_id,
 * created_at, id).
 */
@Repository
class TransactionHistoryRepository {

  private static final String SELECT =
      """
      SELECT p.id, p.journal_entry_id, p.amount, p.currency, p.created_at, je.type, je.description
      FROM postings p
      JOIN journal_entries je ON je.id = p.journal_entry_id
      WHERE p.account_id = :accountId
      """;
  private static final String ORDER = " ORDER BY p.created_at DESC, p.id DESC LIMIT :limit";

  private static final RowMapper<TransactionResponse> MAPPER =
      (rs, rowNum) ->
          new TransactionResponse(
              rs.getObject("id", UUID.class),
              rs.getObject("journal_entry_id", UUID.class),
              rs.getString("type"),
              rs.getLong("amount"),
              rs.getString("currency"),
              rs.getString("description"),
              rs.getObject("created_at", OffsetDateTime.class).toInstant());

  private final NamedParameterJdbcTemplate jdbc;

  TransactionHistoryRepository(NamedParameterJdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  List<TransactionResponse> findPage(UUID accountId, TimeCursor after, int limit) {
    MapSqlParameterSource params =
        new MapSqlParameterSource().addValue("accountId", accountId).addValue("limit", limit);
    if (after == null) {
      return jdbc.query(SELECT + ORDER, params, MAPPER);
    }
    params
        .addValue("cursorCreatedAt", OffsetDateTime.ofInstant(after.createdAt(), ZoneOffset.UTC))
        .addValue("cursorId", after.id());
    return jdbc.query(
        SELECT + " AND (p.created_at, p.id) < (:cursorCreatedAt, :cursorId)" + ORDER,
        params,
        MAPPER);
  }
}
