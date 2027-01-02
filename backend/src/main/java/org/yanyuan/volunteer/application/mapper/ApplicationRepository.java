package org.yanyuan.volunteer.application.mapper;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.yanyuan.volunteer.application.dto.ApplicationSummary;

@Repository
public class ApplicationRepository {
    private final JdbcTemplate jdbc;

    public ApplicationRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public record ConfirmedSlot(UUID opportunityId, String title, Instant startAt, Instant endAt) {}

    public record ApplicationTarget(UUID id, UUID opportunityId, UUID participantId, String status,
                                    Instant submittedAt) {}

    public List<ConfirmedSlot> confirmed(UUID actor, UUID target) {
        return jdbc.query("""
                SELECT a.opportunity_id, o.title, s.starts_at, s.ends_at
                FROM application a JOIN schedule s ON s.opportunity_id = a.opportunity_id
                JOIN opportunity o ON o.id = a.opportunity_id
                WHERE a.participant_id = ? AND a.status = 'CONFIRMED' AND a.opportunity_id <> ?
                ORDER BY s.starts_at, s.ends_at, a.opportunity_id
                """, (rs, row) -> new ConfirmedSlot(rs.getObject(1, UUID.class), rs.getString(2),
                rs.getTimestamp(3).toInstant(), rs.getTimestamp(4).toInstant()), actor, target);
    }

    public boolean active(UUID id, UUID actor) {
        return jdbc.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM application WHERE opportunity_id = ? AND participant_id = ?
                    AND status IN ('CONFIRMED', 'PENDING'))
                """, Boolean.class, id, actor);
    }

    public boolean invited(UUID id, UUID actor) {
        return jdbc.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM invitation WHERE opportunity_id = ? AND invitee_id = ? AND status = 'PENDING')
                """, Boolean.class, id, actor);
    }

    public void insert(UUID application, UUID id, UUID actor, String status, int version, Instant deadline) {
        jdbc.update("""
                INSERT INTO application(id, opportunity_id, participant_id, status, template_version, submitted_at, deadline)
                VALUES (?, ?, ?, ?, ?, clock_timestamp(), ?)
                """, application, id, actor, status, version, deadline == null ? null : Timestamp.from(deadline));
    }

    public Optional<ApplicationTarget> findTarget(UUID application) {
        return selectTarget(application, false);
    }

    public Optional<ApplicationTarget> lockTarget(UUID application) {
        return selectTarget(application, true);
    }

    private Optional<ApplicationTarget> selectTarget(UUID application, boolean lock) {
        String sql = """
                SELECT id, opportunity_id, participant_id, status, submitted_at FROM application WHERE id = ?
                """ + (lock ? " FOR UPDATE" : "");
        return jdbc.query(sql, (rs, row) -> new ApplicationTarget(rs.getObject(1, UUID.class),
                rs.getObject(2, UUID.class), rs.getObject(3, UUID.class), rs.getString(4),
                rs.getTimestamp(5).toInstant()), application)
                .stream().findFirst();
    }

    // 审核决定的条件状态更新是确认与拒绝共用的守卫，仅真正改变一行才继续后续释放或通知。
    public boolean decide(UUID application, String target) {
        return jdbc.update("UPDATE application SET status = ? WHERE id = ? AND status = 'PENDING'",
                target, application) == 1;
    }

    // 旧状态条件更新是取消、拒绝与超时共用的释放守卫，只有实际改变一行才允许释放名额。
    public boolean cancel(UUID application, UUID participant) {
        return jdbc.update("""
                UPDATE application SET status = 'CANCELLED'
                WHERE id = ? AND participant_id = ? AND status IN ('PENDING', 'CONFIRMED')
                """, application, participant) == 1;
    }

    public long countMine(UUID participant, String status) {
        if (status == null) {
            return jdbc.queryForObject("SELECT count(*) FROM application WHERE participant_id = ?",
                    Long.class, participant);
        }
        return jdbc.queryForObject("SELECT count(*) FROM application WHERE participant_id = ? AND status = ?",
                Long.class, participant, status);
    }

    public List<ApplicationSummary> findMine(UUID participant, String status, int size, long offset) {
        var args = new ArrayList<Object>();
        args.add(participant);
        var where = new StringBuilder(" WHERE a.participant_id = ?");
        if (status != null) {
            where.append(" AND a.status = ?");
            args.add(status);
        }
        where.append('\n');
        args.add(size);
        args.add(offset);
        // 摘要使用全部时段的最早开始与最晚结束；时间相同按报名 ID 倒序保证分页稳定。
        return jdbc.query("""
                SELECT a.id, a.opportunity_id, o.title, a.status, a.submitted_at,
                       (SELECT min(s.starts_at) FROM schedule s WHERE s.opportunity_id = a.opportunity_id) AS start_at,
                       (SELECT max(s.ends_at) FROM schedule s WHERE s.opportunity_id = a.opportunity_id) AS end_at
                FROM application a
                JOIN opportunity o ON o.id = a.opportunity_id
                """ + where + """
                ORDER BY a.submitted_at DESC, a.id DESC
                LIMIT ? OFFSET ?
                """, (rs, row) -> {
            var start = rs.getTimestamp("start_at");
            var end = rs.getTimestamp("end_at");
            return new ApplicationSummary(rs.getObject("id", UUID.class), rs.getObject("opportunity_id", UUID.class),
                    rs.getString("title"), rs.getString("status"), rs.getTimestamp("submitted_at").toInstant(),
                    start == null ? null : start.toInstant(), end == null ? null : end.toInstant());
        }, args.toArray());
    }
}
