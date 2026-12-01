package com.sebastianleon.ledger.audit;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sebastianleon.ledger.audit.dto.ActivityResponse;
import com.sebastianleon.ledger.common.pagination.TimeCursor;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/** Solo INSERT y SELECT: el rol de la app no tiene UPDATE ni DELETE sobre audit_events. */
@Repository
class AuditRepository {

  private static final TypeReference<Map<String, Object>> MAP = new TypeReference<>() {};

  private final NamedParameterJdbcTemplate jdbc;
  private final ObjectMapper objectMapper;

  AuditRepository(NamedParameterJdbcTemplate jdbc, ObjectMapper objectMapper) {
    this.jdbc = jdbc;
    this.objectMapper = objectMapper;
  }

  void insert(AuditEvent event) {
    jdbc.update(
        """
        INSERT INTO audit_events
            (actor_id, action, resource_id, ip, user_agent, metadata, created_at)
        VALUES (:actorId, :action, :resourceId, :ip, :userAgent, CAST(:metadata AS jsonb), :createdAt)
        """,
        new MapSqlParameterSource()
            .addValue("actorId", event.actorId())
            .addValue("action", event.action().name())
            .addValue("resourceId", event.resourceId())
            .addValue("ip", event.ip())
            .addValue("userAgent", event.userAgent())
            .addValue("metadata", toJson(event.metadata()))
            .addValue("createdAt", OffsetDateTime.ofInstant(event.createdAt(), ZoneOffset.UTC)));
  }

  List<ActivityResponse> findPage(UUID actorId, TimeCursor after, int limit) {
    String sql =
        "SELECT id, action, resource_id, ip, user_agent, metadata::text AS metadata, created_at"
            + " FROM audit_events WHERE actor_id = :actorId"
            + (after == null ? "" : " AND (created_at, id) < (:cursorCreatedAt, :cursorId)")
            + " ORDER BY created_at DESC, id DESC LIMIT :limit";
    MapSqlParameterSource params =
        new MapSqlParameterSource().addValue("actorId", actorId).addValue("limit", limit);
    if (after != null) {
      params
          .addValue("cursorCreatedAt", OffsetDateTime.ofInstant(after.createdAt(), ZoneOffset.UTC))
          .addValue("cursorId", after.id());
    }
    return jdbc.query(sql, params, mapper());
  }

  private RowMapper<ActivityResponse> mapper() {
    return (rs, i) ->
        new ActivityResponse(
            rs.getObject("id", UUID.class),
            rs.getString("action"),
            rs.getString("resource_id"),
            rs.getString("ip"),
            rs.getString("user_agent"),
            fromJson(rs.getString("metadata")),
            rs.getObject("created_at", OffsetDateTime.class).toInstant());
  }

  private String toJson(Map<String, Object> metadata) {
    try {
      return objectMapper.writeValueAsString(metadata);
    } catch (JsonProcessingException e) {
      throw new IllegalStateException("Could not serialize audit metadata", e);
    }
  }

  private Map<String, Object> fromJson(String json) {
    try {
      return objectMapper.readValue(json, MAP);
    } catch (JsonProcessingException e) {
      throw new IllegalStateException("Could not read audit metadata", e);
    }
  }
}
