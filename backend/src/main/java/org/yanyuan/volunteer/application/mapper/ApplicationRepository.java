package org.yanyuan.volunteer.application.mapper;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class ApplicationRepository {
    private final JdbcTemplate jdbc;

    public ApplicationRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public record ConfirmedSlot(UUID opportunityId, String title, Instant startAt, Instant endAt) {}

    public List<ConfirmedSlot> confirmed(UUID actor, UUID target) {
        return jdbc.query("""
                SELECT a.opportunity_id, o.title, s.starts_at, s.ends_at
                FROM application a JOIN schedule s ON s.opportunity_id = a.opportunity_id
                JOIN opportunity o ON o.id = a.opportunity_id
                WHERE a.participant_id = ? AND a.status = 'CONFIRMED' AND a.opportunity_id <> ?
                ORDER BY s.starts_at, s.ends_at, a.opportunity_id
                """, (rs, row) -> new ConfirmedSlot(rs.getObject(1, UUID.class), rs.getString(2),
                rs.getTimestamp(3).toInstant(), rs.getTimestamp(4).toInstant()), actor, target);
    }

    public boolean active(UUID id, UUID actor) {
        return jdbc.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM application WHERE opportunity_id = ? AND participant_id = ?
                    AND status IN ('CONFIRMED', 'PENDING'))
                """, Boolean.class, id, actor);
    }

    public boolean invited(UUID id, UUID actor) {
        return jdbc.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM invitation WHERE opportunity_id = ? AND invitee_id = ? AND status = 'PENDING')
                """, Boolean.class, id, actor);
    }

    public void insert(UUID application, UUID id, UUID actor, String status, int version, Instant deadline) {
        jdbc.update("""
                INSERT INTO application(id, opportunity_id, participant_id, status, template_version, submitted_at, deadline)
                VALUES (?, ?, ?, ?, ?, clock_timestamp(), ?)
                """, application, id, actor, status, version, deadline == null ? null : Timestamp.from(deadline));
    }
}
