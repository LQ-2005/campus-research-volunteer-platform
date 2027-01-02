package org.yanyuan.volunteer.waitlist.mapper;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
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

    // WL-02 退出：条件更新只结束仍在排队的记录，票号保留允许空号；position 按 WAITING 实时计算，无需改号。
    public Optional<UUID> leave(UUID opportunityId, UUID actor) {
        var left = jdbc.query("""
                UPDATE waitlist_entry SET status = 'CANCELLED'
                WHERE opportunity_id = ? AND participant_id = ? AND status = 'WAITING'
                RETURNING id
                """, (rs, num) -> rs.getObject("id", UUID.class), opportunityId, actor);
        if (left.isEmpty()) return Optional.empty();
        // 退出、失效或补位转入报名时同事务删除临时快照与授权（waitlist_field 级联）。
        jdbc.update("DELETE FROM waitlist_consent WHERE waitlist_id = ?", left.get(0));
        return Optional.of(left.get(0));
    }

    /** WL-03 行数据：application_status/deadline 仅在候补已补位时用于计算补位确认时限。 */
    public record WaitlistRow(UUID id, UUID opportunityId, String title, long ticket, String status,
                              Instant joinedAt, String applicationStatus, Instant deadline) {}

    public long countMine(UUID actor) {
        return jdbc.queryForObject(
                "SELECT count(*) FROM waitlist_entry WHERE participant_id = ?", Long.class, actor);
    }

    public List<WaitlistRow> findMine(UUID actor, int limit, long offset) {
        return jdbc.query("""
                SELECT w.id, w.opportunity_id, o.title, w.ticket, w.status, w.joined_at,
                       a.status AS application_status, a.deadline
                FROM waitlist_entry w
                JOIN opportunity o ON o.id = w.opportunity_id
                LEFT JOIN application a ON a.id = w.application_id
                WHERE w.participant_id = ?
                ORDER BY w.joined_at DESC, w.id DESC
                LIMIT ? OFFSET ?
                """, (rs, num) -> new WaitlistRow(rs.getObject("id", UUID.class),
                rs.getObject("opportunity_id", UUID.class), rs.getString("title"), rs.getLong("ticket"),
                rs.getString("status"), rs.getTimestamp("joined_at").toInstant(),
                rs.getString("application_status"),
                rs.getTimestamp("deadline") == null ? null : rs.getTimestamp("deadline").toInstant()),
                actor, limit, offset);
    }

    // WL-03 序号：WAITING 按该活动有效队列实时计算；其他状态按加入时的票号顺序计算，原票号不变。
    public long positionOf(UUID opportunityId, long ticket, String status) {
        if ("WAITING".equals(status)) {
            return jdbc.queryForObject("""
                    SELECT count(*) FROM waitlist_entry
                    WHERE opportunity_id = ? AND status = 'WAITING' AND ticket <= ?
                    """, Long.class, opportunityId, ticket);
        }
        return jdbc.queryForObject(
                "SELECT count(*) FROM waitlist_entry WHERE opportunity_id = ? AND ticket <= ?",
                Long.class, opportunityId, ticket);
    }
}
