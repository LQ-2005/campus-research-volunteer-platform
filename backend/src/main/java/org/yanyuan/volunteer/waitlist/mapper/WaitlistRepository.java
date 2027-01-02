package org.yanyuan.volunteer.waitlist.mapper;

import java.time.Instant;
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

    /** WL-01 入队结果：position 按该活动仍在 WAITING 的票号升序从 1 计算。 */
    public record Joined(long position, Instant joinedAt) {}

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

    // 活动行已加锁，票号取当前最大值加一，允许空号；WAITING 行由部分唯一索引兜底去重。
    public Joined join(UUID waitlistId, UUID opportunityId, UUID actor) {
        record Row(long ticket, Instant joinedAt) {}
        var row = jdbc.queryForObject("""
                INSERT INTO waitlist_entry(id, opportunity_id, participant_id, ticket, status)
                VALUES (?, ?, ?, COALESCE((SELECT MAX(ticket) FROM waitlist_entry WHERE opportunity_id = ?), 0) + 1,
                        'WAITING')
                RETURNING ticket, joined_at
                """, (rs, num) -> new Row(rs.getLong("ticket"), rs.getTimestamp("joined_at").toInstant()),
                waitlistId, opportunityId, actor, opportunityId);
        long position = jdbc.queryForObject("""
                SELECT count(*) FROM waitlist_entry
                WHERE opportunity_id = ? AND status = 'WAITING' AND ticket <= ?
                """, Long.class, opportunityId, row.ticket());
        return new Joined(position, row.joinedAt());
    }

    public String title(UUID opportunityId) {
        return jdbc.queryForObject("SELECT title FROM opportunity WHERE id = ?", String.class, opportunityId);
    }
}
