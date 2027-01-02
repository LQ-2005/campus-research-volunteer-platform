package org.yanyuan.volunteer.waitlist.mapper;

import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class WaitlistRepository {
    private final JdbcTemplate jdbc;

    public WaitlistRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void invalidateForWithdrawal(UUID id) {
        jdbc.update("""
                UPDATE waitlist_entry SET status = 'EXPIRED', reason = '活动撤销'
                WHERE opportunity_id = ? AND status = 'WAITING'
                """, id);
    }
}
