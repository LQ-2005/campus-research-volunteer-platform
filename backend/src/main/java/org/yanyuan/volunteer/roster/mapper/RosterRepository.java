package org.yanyuan.volunteer.roster.mapper;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.yanyuan.volunteer.roster.dto.ApplicationRosterItem;

@Repository
public class RosterRepository {
    private final JdbcTemplate jdbc;

    public RosterRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public record Activity(UUID id, UUID ownerId, String title, String mode) {}

    public Optional<Activity> findActivity(UUID id) {
        return jdbc.query("""
                SELECT id, owner_id, title, application_mode FROM opportunity WHERE id = ?
                """, (rs, row) -> new Activity(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class),
                rs.getString(3), rs.getString(4)), id).stream().findFirst();
    }

    public Instant currentTime() {
        return jdbc.queryForObject("SELECT clock_timestamp()", (rs, row) -> rs.getTimestamp(1).toInstant());
    }

    public long count(UUID opportunity, String status) {
        if (status == null) {
            return jdbc.queryForObject("SELECT count(*) FROM application WHERE opportunity_id = ?",
                    Long.class, opportunity);
        }
        return jdbc.queryForObject(
                "SELECT count(*) FROM application WHERE opportunity_id = ? AND status = ?",
                Long.class, opportunity, status);
    }

    public List<ApplicationRosterItem> findPage(UUID opportunity, String status, int size, long offset,
                                                ContactResolver contacts) {
        var args = new ArrayList<Object>();
        var where = new StringBuilder(" WHERE a.opportunity_id = ?");
        args.add(opportunity);
        if (status != null) {
            where.append(" AND a.status = ?");
            args.add(status);
        }
        where.append('\n');
        args.add(size);
        args.add(offset);
        // 名单按提交时间倒序稳定分页；摘要使用全部时段的最早开始与最晚结束。
        record Row(UUID id, UUID opportunityId, String title, String status, Instant submittedAt,
                   Instant startAt, Instant endAt) {}
        var rows = jdbc.query("""
                SELECT a.id, a.opportunity_id, o.title, a.status, a.submitted_at,
                       (SELECT min(s.starts_at) FROM schedule s WHERE s.opportunity_id = a.opportunity_id) AS start_at,
                       (SELECT max(s.ends_at) FROM schedule s WHERE s.opportunity_id = a.opportunity_id) AS end_at
                FROM application a
                JOIN opportunity o ON o.id = a.opportunity_id
                """ + where + """
                ORDER BY a.submitted_at DESC, a.id DESC
                LIMIT ? OFFSET ?
                """, (rs, rowNum) -> new Row(rs.getObject("id", UUID.class), rs.getObject("opportunity_id", UUID.class),
                rs.getString("title"), rs.getString("status"), rs.getTimestamp("submitted_at").toInstant(),
                rs.getTimestamp("start_at") == null ? null : rs.getTimestamp("start_at").toInstant(),
                rs.getTimestamp("end_at") == null ? null : rs.getTimestamp("end_at").toInstant()), args.toArray());
        var revealed = contacts.resolve(rows.stream().map(Row::id).toList());
        return rows.stream().map(row -> new ApplicationRosterItem(row.id(), row.opportunityId(), row.title(),
                row.status(), row.submittedAt(), row.startAt(), row.endAt(),
                revealed.contactOf(row.id(), row.status()), revealed.expiredOf(row.id()))).toList();
    }

    /** 联系方式的可见性与解密由服务层决定，仓库只负责批量取数。 */
    public interface ContactResolver {
        ContactView resolve(List<UUID> applications);

        interface ContactView {
            Map<String, String> contactOf(UUID application, String status);

            boolean expiredOf(UUID application);
        }
    }
}
