package org.yanyuan.volunteer.application.mapper;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class ApplicationDetailRepository {
    private final JdbcTemplate jdbc;

    public ApplicationDetailRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public record Row(UUID id, UUID opportunityId, UUID participantId, UUID ownerId, String status,
                      Instant submittedAt, String title, Instant startAt, Instant endAt) {}

    public Optional<Row> find(UUID id) {
        return jdbc.query("""
                SELECT a.id, a.opportunity_id, a.participant_id, o.owner_id, a.status, a.submitted_at, o.title,
                       (SELECT min(s.starts_at) FROM schedule s WHERE s.opportunity_id = a.opportunity_id) AS start_at,
                       (SELECT max(s.ends_at) FROM schedule s WHERE s.opportunity_id = a.opportunity_id) AS end_at
                FROM application a JOIN opportunity o ON o.id = a.opportunity_id
                WHERE a.id = ?
                """, (rs, row) -> new Row(rs.getObject("id", UUID.class), rs.getObject("opportunity_id", UUID.class),
                rs.getObject("participant_id", UUID.class), rs.getObject("owner_id", UUID.class),
                rs.getString("status"), rs.getTimestamp("submitted_at").toInstant(), rs.getString("title"),
                instant(rs.getTimestamp("start_at")), instant(rs.getTimestamp("end_at"))), id).stream().findFirst();
    }

    private static Instant instant(Timestamp value) { return value == null ? null : value.toInstant(); }

    public Instant currentTime() {
        return jdbc.queryForObject("SELECT clock_timestamp()", Timestamp.class).toInstant();
    }
}
