package org.yanyuan.volunteer.application.mapper;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.yanyuan.volunteer.application.dto.ApplicationResult;

@Repository
public class IdempotencyRepository {
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    public IdempotencyRepository(JdbcTemplate jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    public record Key(UUID actor, UUID resource, UUID request) {}

    // 同事务内占用请求键。只有记录最终结果后才提交，异常回滚不会留下占位行。
    public Optional<ApplicationResult> begin(String operation, Key key, String hash, int successStatus,
                                             Class<?> successType) {
        int claimed = jdbc.update("""
                INSERT INTO idempotency_record(actor_id, operation, resource_id, request_key, request_hash,
                                               http_status, response_body, created_at, expires_at)
                VALUES (?, ?, ?, ?, ?, 0, '{}', clock_timestamp(), clock_timestamp() + interval '24 hours')
                ON CONFLICT (actor_id, operation, resource_id, request_key) DO UPDATE SET
                    request_hash = excluded.request_hash, created_at = excluded.created_at,
                    expires_at = excluded.expires_at, http_status = 0, response_body = '{}'
                WHERE idempotency_record.expires_at <= clock_timestamp()
                """, key.actor(), operation, key.resource(), key.request(), hash);
        if (claimed == 1) return Optional.empty();
        return Optional.of(jdbc.queryForObject("""
                SELECT request_hash, http_status, response_body FROM idempotency_record
                WHERE actor_id = ? AND operation = ? AND resource_id = ? AND request_key = ?
                """, (rs, row) -> {
            if (!hash.equals(rs.getString(1))) {
                return ApplicationResult.error(409, "IDEMPOTENCY_KEY_REUSED", "该请求键已用于其他请求内容");
            }
            try {
                int status = rs.getInt(2);
                Object body = status == successStatus
                        ? json.readValue(rs.getString(3), successType)
                        : json.readValue(rs.getString(3), ApplicationResult.ErrorBody.class);
                return new ApplicationResult(status, body);
            } catch (JsonProcessingException ex) {
                throw new IllegalStateException(ex);
            }
        }, key.actor(), operation, key.resource(), key.request()));
    }

    public void complete(String operation, Key key, ApplicationResult result) {
        try {
            int rows = jdbc.update("""
                    UPDATE idempotency_record SET http_status = ?, response_body = ?::jsonb,
                        expires_at = clock_timestamp() + interval '24 hours'
                    WHERE actor_id = ? AND operation = ? AND resource_id = ? AND request_key = ?
                    """, result.status(), json.writeValueAsString(result.body()), key.actor(), operation,
                    key.resource(), key.request());
            if (rows != 1) throw new IllegalStateException();
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException(ex);
        }
    }
}
