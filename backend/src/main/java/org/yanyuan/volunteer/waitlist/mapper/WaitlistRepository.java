package org.yanyuan.volunteer.waitlist.mapper;

import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class WaitlistRepository {
    private final JdbcTemplate jdbc;

    public WaitlistRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<UUID> invalidateForWithdrawal(UUID id) {
        return jdbc.queryForList("""
                UPDATE waitlist_entry SET status = 'EXPIRED', reason = '活动撤销'
                WHERE opportunity_id = ? AND status = 'WAITING'
                RETURNING participant_id
                """, UUID.class, id);
    }
}
