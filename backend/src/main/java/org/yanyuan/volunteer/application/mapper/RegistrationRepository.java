package org.yanyuan.volunteer.application.mapper;

import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class RegistrationRepository {
    private final JdbcTemplate jdbc;

    public RegistrationRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void invalidateForWithdrawal(UUID id) {
        jdbc.update("""
                UPDATE application SET status = 'INVALIDATED', reason = '活动撤销'
                WHERE opportunity_id = ? AND status IN ('PENDING', 'CONFIRMED')
                """, id);
        jdbc.update("""
                UPDATE invitation SET status = 'INVALIDATED'
                WHERE opportunity_id = ? AND status = 'PENDING'
                """, id);
    }
}
