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
}
