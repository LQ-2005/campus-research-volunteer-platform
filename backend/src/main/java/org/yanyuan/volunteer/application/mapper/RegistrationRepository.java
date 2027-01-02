package org.yanyuan.volunteer.application.mapper;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class RegistrationRepository {
    private final JdbcTemplate jdbc;

    public RegistrationRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Set<UUID> invalidateForWithdrawal(UUID id) {
        var affected = new HashSet<>(jdbc.queryForList("""
                UPDATE application SET status = 'INVALIDATED', reason = '活动撤销'
                WHERE opportunity_id = ? AND status IN ('PENDING', 'CONFIRMED')
                RETURNING participant_id
                """, UUID.class, id));
        affected.addAll(jdbc.queryForList("""
                UPDATE invitation SET status = 'INVALIDATED'
                WHERE opportunity_id = ? AND status = 'PENDING'
                RETURNING invitee_id
                """, UUID.class, id));
        return affected;
    }
}
