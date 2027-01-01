package org.yanyuan.volunteer.opportunity.mapper;

import java.sql.Timestamp;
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
