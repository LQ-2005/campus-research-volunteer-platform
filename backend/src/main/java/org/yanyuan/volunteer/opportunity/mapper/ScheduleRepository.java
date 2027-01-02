package org.yanyuan.volunteer.opportunity.mapper;

import java.sql.Timestamp;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.yanyuan.volunteer.opportunity.dto.OpportunityCreateRequest.Schedule;

@Repository
public class ScheduleRepository {
    private final JdbcTemplate jdbc;

    public ScheduleRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<Schedule> findByOpportunity(UUID id) {
        return jdbc.query("""
                SELECT starts_at, ends_at, location FROM schedule
                WHERE opportunity_id = ? ORDER BY starts_at, ends_at
                """, (rs, row) -> {
            var start = rs.getTimestamp("starts_at").toInstant();
            var end = rs.getTimestamp("ends_at").toInstant();
            return new Schedule(start, end, rs.getString("location"),
                    Math.toIntExact(Duration.between(start, end).toMinutes()));
        }, id);
    }

    public void replace(UUID id, List<Schedule> schedules) {
        jdbc.update("DELETE FROM schedule WHERE opportunity_id = ?", id);
        saveAll(id, schedules);
    }

    public void saveAll(UUID id, List<Schedule> schedules) {
        jdbc.batchUpdate("""
                INSERT INTO schedule(id, opportunity_id, starts_at, ends_at, location) VALUES (?, ?, ?, ?, ?)
                """, schedules, 100, (ps, slot) -> {
            ps.setObject(1, UUID.randomUUID());
            ps.setObject(2, id);
            ps.setTimestamp(3, Timestamp.from(slot.startAt()));
            ps.setTimestamp(4, Timestamp.from(slot.endAt()));
            ps.setString(5, slot.location());
        });
    }
}
