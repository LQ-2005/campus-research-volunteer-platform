package org.yanyuan.volunteer.audit.mapper;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class DisclosureRepository {
    private final JdbcTemplate jdbc;

    public DisclosureRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public record Grant(Instant grantedAt, int templateVersion, String visiblePhase, Instant retainUntil,
                        Instant revokedAt, List<String> fields) {}

    public Optional<Grant> find(UUID applicationId) {
        return jdbc.query("""
                SELECT d.granted_at, d.template_version, d.visible_phase, d.retain_until, d.revoked_at,
                       ARRAY(SELECT f.field_code FROM disclosure_field f
                             WHERE f.application_id = d.application_id ORDER BY f.field_code) AS fields
                FROM disclosure d WHERE d.application_id = ?
                """, (rs, row) -> new Grant(rs.getTimestamp("granted_at").toInstant(), rs.getInt("template_version"),
                rs.getString("visible_phase"), rs.getTimestamp("retain_until").toInstant(),
                rs.getTimestamp("revoked_at") == null ? null : rs.getTimestamp("revoked_at").toInstant(),
                List.of((String[]) rs.getArray("fields").getArray())), applicationId).stream().findFirst();
    }

    public Map<String, byte[]> values(UUID applicationId, List<String> fields) {
        var result = new HashMap<String, byte[]>();
        if (fields.isEmpty()) return result;
        var sql = new StringBuilder("""
                SELECT field_code, encrypted_value FROM application_value
                WHERE application_id = ? AND encrypted_value IS NOT NULL AND field_code IN (""");
        var args = new ArrayList<Object>();
        args.add(applicationId);
        for (int i = 0; i < fields.size(); i++) {
            if (i > 0) sql.append(", ");
            sql.append("?");
            args.add(fields.get(i));
        }
        sql.append(")");
        jdbc.query(sql.toString(), rs -> { result.put(rs.getString(1), rs.getBytes(2)); }, args.toArray());
        return result;
    }

    public void grant(UUID application, int version, Instant until, List<String> fields, Map<String, byte[]> values) {
        jdbc.update("""
                INSERT INTO disclosure(application_id, granted_at, template_version, visible_phase, retain_until)
                VALUES (?, clock_timestamp(), ?, 'CONFIRMED', ?)
                """, application, version, Timestamp.from(until));
        jdbc.batchUpdate("INSERT INTO disclosure_field(application_id, field_code) VALUES (?, ?)",
                fields, 100, (ps, field) -> {
                    ps.setObject(1, application);
                    ps.setString(2, field);
                });
        jdbc.batchUpdate("INSERT INTO application_value(application_id, field_code, encrypted_value) VALUES (?, ?, ?)",
                values.entrySet(), 100, (ps, value) -> {
                    ps.setObject(1, application);
                    ps.setString(2, value.getKey());
                    ps.setBytes(3, value.getValue());
                });
    }
}
