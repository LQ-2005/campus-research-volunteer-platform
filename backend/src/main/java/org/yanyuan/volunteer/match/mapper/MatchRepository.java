package org.yanyuan.volunteer.match.mapper;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class MatchRepository {
    private final JdbcTemplate jdbc;

    public MatchRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Instant currentTime() {
        return jdbc.queryForObject("SELECT clock_timestamp()", Instant.class);
    }

    /** 可参与的候选：招募中、未截止、时段未开始；问卷无时段不受开始时间约束。 */
    public List<Candidate> candidates(Instant now) {
        return jdbc.query("""
                SELECT o.id, o.title, o.kind, o.eligibility,
                       (SELECT min(s.starts_at) FROM schedule s WHERE s.opportunity_id = o.id) AS start_at,
                       (SELECT max(s.ends_at) FROM schedule s WHERE s.opportunity_id = o.id) AS end_at
                FROM opportunity o
                WHERE o.status = 'RECRUITING' AND o.deadline_at > ?
                  AND (NOT EXISTS (SELECT 1 FROM schedule s WHERE s.opportunity_id = o.id)
                       OR (SELECT min(s.starts_at) FROM schedule s WHERE s.opportunity_id = o.id) > ?)
                ORDER BY o.id
                """, (rs, row) -> {
            var start = rs.getObject("start_at", Timestamp.class);
            var end = rs.getObject("end_at", Timestamp.class);
            return new Candidate(rs.getObject("id", UUID.class), rs.getString("title"), rs.getString("kind"),
                    rs.getString("eligibility"), start == null ? null : start.toInstant(),
                    end == null ? null : end.toInstant());
        }, Timestamp.from(now), Timestamp.from(now));
    }

    public record Candidate(UUID id, String title, String kind, String eligibility, Instant startAt, Instant endAt) {}

    public record Slot(UUID opportunityId, Instant startAt, Instant endAt) {}

    public List<Slot> schedules(UUID opportunityId) {
        return jdbc.query("""
                SELECT opportunity_id, starts_at, ends_at FROM schedule
                WHERE opportunity_id = ? ORDER BY starts_at, ends_at
                """, (rs, row) -> new Slot(rs.getObject(1, UUID.class),
                rs.getTimestamp(2).toInstant(), rs.getTimestamp(3).toInstant()), opportunityId);
    }

    /** 仅可用窗口参与匹配；不可用时段不拦截也不加分。 */
    public List<Slot> availability(UUID actor) {
        return jdbc.query("""
                SELECT starts_at, ends_at FROM availability
                WHERE account_id = ? AND available ORDER BY starts_at, ends_at
                """, (rs, row) -> new Slot(null, rs.getTimestamp(1).toInstant(), rs.getTimestamp(2).toInstant()),
                actor);
    }

    /** 与本人已确认报名的活动时段比对，供冲突标注；自身活动已在候选 SQL 之外。 */
    public List<ConfirmedActivity> confirmed(UUID actor) {
        return jdbc.query("""
                SELECT DISTINCT a.opportunity_id, o.title, s.starts_at, s.ends_at
                FROM application a
                JOIN schedule s ON s.opportunity_id = a.opportunity_id
                JOIN opportunity o ON o.id = a.opportunity_id
                WHERE a.participant_id = ? AND a.status = 'CONFIRMED'
                ORDER BY a.opportunity_id, s.starts_at, s.ends_at
                """, (rs, row) -> new ConfirmedActivity(rs.getObject(1, UUID.class), rs.getString(2),
                rs.getTimestamp(3).toInstant(), rs.getTimestamp(4).toInstant()), actor);
    }

    public record ConfirmedActivity(UUID opportunityId, String title, Instant startAt, Instant endAt) {}
}
