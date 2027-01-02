package org.yanyuan.volunteer.audit.mapper;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class DisclosureRepository {
    private final JdbcTemplate jdbc;

    public DisclosureRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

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

    /** 名单与详情读取：授权行连同披露字段与快照值一次取出，可见性与解密在服务层逐次校验。 */
    public List<Disclosed> load(List<UUID> applications) {
        if (applications.isEmpty()) return List.of();
        String placeholders = String.join(",", java.util.Collections.nCopies(applications.size(), "?"));
        return jdbc.query("""
                SELECT d.application_id, d.visible_phase, d.retain_until, d.revoked_at,
                       df.field_code, v.encrypted_value, v.value_text
                FROM disclosure d
                JOIN disclosure_field df ON df.application_id = d.application_id
                LEFT JOIN application_value v
                    ON v.application_id = d.application_id AND v.field_code = df.field_code
                WHERE d.application_id IN (%s)
                ORDER BY d.application_id, df.field_code
                """.formatted(placeholders), (rs, row) -> new Disclosed(rs.getObject("application_id", UUID.class),
                rs.getString("visible_phase"), rs.getTimestamp("retain_until").toInstant(),
                rs.getTimestamp("revoked_at") == null ? null : rs.getTimestamp("revoked_at").toInstant(),
                rs.getString("field_code"), rs.getBytes("encrypted_value"), rs.getString("value_text")),
                applications.toArray());
    }

    public record Disclosed(UUID applicationId, String phase, Instant retainUntil, Instant revokedAt,
                            String fieldCode, byte[] encrypted, String plaintext) {}
}
