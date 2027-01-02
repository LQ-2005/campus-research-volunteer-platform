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

    public boolean isWaiting(UUID id, UUID actor) {
        return jdbc.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM waitlist_entry
                    WHERE opportunity_id = ? AND participant_id = ? AND status = 'WAITING')
                """, Boolean.class, id, actor);
    }

    public boolean hasPriority(UUID id) {
        return jdbc.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM waitlist_entry WHERE opportunity_id = ? AND status = 'WAITING')
                   AND EXISTS (SELECT 1 FROM promotion_event WHERE opportunity_id = ? AND status = 'PENDING')
                """, Boolean.class, id, id);
    }

    public List<UUID> invalidateForWithdrawal(UUID id) {
        return jdbc.queryForList("""
                UPDATE waitlist_entry SET status = 'EXPIRED', reason = '活动撤销'
                WHERE opportunity_id = ? AND status = 'WAITING'
                RETURNING participant_id
                """, UUID.class, id);
    }

    // 只有队列非空时才登记补位事件；同一来源报名最多产生一个事件。
    public void registerPromotion(UUID opportunityId, UUID applicationId) {
        jdbc.update("""
                INSERT INTO promotion_event(id, opportunity_id, application_id)
                SELECT ?, ?, ?
                WHERE EXISTS (SELECT 1 FROM waitlist_entry WHERE opportunity_id = ? AND status = 'WAITING')
                ON CONFLICT (application_id) DO NOTHING
                """, UUID.randomUUID(), opportunityId, applicationId, opportunityId);
    }
}
