package org.yanyuan.volunteer.opportunity.mapper;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.yanyuan.volunteer.opportunity.dto.OpportunityCreateRequest;

@Repository
public class OpportunityRepository {
    private final JdbcTemplate jdbc;

    public OpportunityRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Instant currentTime() {
        return jdbc.queryForObject("SELECT clock_timestamp()", Timestamp.class).toInstant();
    }

    public void save(UUID id, UUID owner, OpportunityCreateRequest request) {
        jdbc.update("""
                INSERT INTO opportunity(id, owner_id, kind, title, description, status, deadline_at,
                                        application_mode, capacity, occupied, eligibility, materials)
                VALUES (?, ?, ?, ?, ?, 'RECRUITING', ?, ?, ?, 0, ?, ?)
                """, id, owner, request.type(), request.title().strip(), request.description().strip(),
                Timestamp.from(request.deadline()), request.applicationMode(), request.capacity(),
                request.eligibilityRequirements(), request.itemRequirements());
    }
}
