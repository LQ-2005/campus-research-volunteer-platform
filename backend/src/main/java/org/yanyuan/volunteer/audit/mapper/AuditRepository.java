package org.yanyuan.volunteer.audit.mapper;

import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class AuditRepository {
    private final JdbcTemplate jdbc;

    public AuditRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void appendAccessDenied(UUID actor, String action, String reason, UUID traceId) {
        jdbc.update("""
                INSERT INTO audit_event(id, actor_id, action, result, reason, request_id)
                VALUES (?, ?, ?, 'DENIED', ?, ?)
                """, UUID.randomUUID(), actor, action, reason, traceId);
    }

    public void append(UUID actor, UUID decision, String result, String reason, UUID traceId) {
        jdbc.update("""
                INSERT INTO audit_event(id, actor_id, decision_id, action, result, reason, request_id)
                VALUES (?, ?, ?, 'ROLE-04', ?, ?, ?)
                """, UUID.randomUUID(), actor, decision, result, reason, traceId);
    }
}
