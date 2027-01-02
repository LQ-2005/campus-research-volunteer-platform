package org.yanyuan.volunteer.opportunity.mapper;

import java.sql.Timestamp;
import java.time.OffsetDateTime;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.yanyuan.volunteer.opportunity.dto.OpportunityCreateRequest;
import org.yanyuan.volunteer.opportunity.dto.OpportunityFilter;
import org.yanyuan.volunteer.opportunity.dto.OpportunitySummary;
import org.yanyuan.volunteer.opportunity.dto.PageOfOpportunitySummaries;

@Repository
public class OpportunityRepository {
    private final JdbcTemplate jdbc;

    public OpportunityRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public PageOfOpportunitySummaries search(OpportunityFilter filter) {
        var args = new ArrayList<Object>();
        var where = new StringBuilder(" WHERE o.status IN ('RECRUITING', 'IN_PROGRESS', 'ENDED')");
        if (filter.type() != null) {
            where.append(" AND o.kind = ?");
            args.add(filter.type());
        }
        if (!filter.keyword().isEmpty()) {
            // 按字面匹配，用户输入的 % 和 _ 不作为通配符。
            where.append(" AND (strpos(lower(o.title), lower(?)) > 0 OR strpos(lower(o.description), lower(?)) > 0)");
            args.add(filter.keyword());
            args.add(filter.keyword());
        }
        if (filter.timeFrom() != null || filter.timeTo() != null) {
            // 两个边界必须命中同一时段，不把多时段之间的空档当作活动时间。
            where.append(" AND EXISTS (SELECT 1 FROM schedule s WHERE s.opportunity_id = o.id");
            if (filter.timeFrom() != null) {
                where.append(" AND s.ends_at > ?");
                args.add(Timestamp.from(filter.timeFrom()));
            }
            if (filter.timeTo() != null) {
                where.append(" AND s.starts_at <= ?");
                args.add(Timestamp.from(filter.timeTo()));
            }
            where.append(")");
        }
        long total = jdbc.queryForObject("SELECT count(*) FROM opportunity o" + where, Long.class, args.toArray());
        long offset = (filter.page() - 1L) * filter.size();
        long pages = Math.ceilDiv(total, filter.size());
        if (offset >= total) {
            return new PageOfOpportunitySummaries(List.of(), filter.page(), filter.size(), total, pages);
        }

        // 先按活动分页，再批量取得本页的时段摘要。无时段的问卷也可按类型或关键词检索。
        args.add(filter.size());
        args.add(offset);
        var items = jdbc.query("""
                WITH selected AS (
                    SELECT o.id, o.title, o.kind, o.status, o.capacity, o.capacity - o.occupied AS remaining,
                           o.application_mode, (o.status = 'ENDED') AS ended,
                           (SELECT min(s.starts_at) FROM schedule s WHERE s.opportunity_id = o.id) AS start_at
                    FROM opportunity o
                """ + where + """

                    ORDER BY ended, start_at NULLS LAST, o.id LIMIT ? OFFSET ?
                )
                SELECT p.*, summary.end_at, summary.location, COALESCE(t.candidate_pool, false) AS candidate_pool
                FROM selected p
                LEFT JOIN template t ON t.opportunity_id = p.id
                LEFT JOIN LATERAL (
                    SELECT max(s.ends_at) AS end_at, (array_agg(s.location ORDER BY s.starts_at, s.ends_at))[1] AS location
                    FROM schedule s WHERE s.opportunity_id = p.id
                ) summary ON true
                ORDER BY p.ended, p.start_at NULLS LAST, p.id
                """, (rs, row) -> {
            var start = rs.getObject("start_at", OffsetDateTime.class);
            var end = rs.getObject("end_at", OffsetDateTime.class);
            return new OpportunitySummary(rs.getObject("id", UUID.class), rs.getString("title"),
                    rs.getString("kind"), rs.getString("status"), start == null ? null : start.toInstant(),
                    end == null ? null : end.toInstant(), rs.getString("location"), rs.getObject("capacity", Integer.class),
                    rs.getObject("remaining", Integer.class), rs.getString("application_mode"), rs.getBoolean("candidate_pool"));
        }, args.toArray());
        return new PageOfOpportunitySummaries(items, filter.page(), filter.size(), total, pages);
    }

    public record DetailRow(UUID id, String title, String kind, String status, Instant deadline,
                            String description, Integer capacity, Integer remaining, String mode,
                            String eligibility, String materials) {}

    public Optional<DetailRow> findById(UUID id) {
        // 已撤销活动仅供历史链接显示状态，非公开的草稿、待审和驳回活动不可查询。
        return jdbc.query("""
                SELECT id, title, kind, status, deadline_at, description, capacity,
                       capacity - occupied AS remaining, application_mode, eligibility, materials
                FROM opportunity
                WHERE id = ? AND status IN ('RECRUITING', 'IN_PROGRESS', 'ENDED', 'WITHDRAWN')
                """, (rs, row) -> new DetailRow(rs.getObject("id", UUID.class), rs.getString("title"),
                rs.getString("kind"), rs.getString("status"), rs.getTimestamp("deadline_at").toInstant(),
                rs.getString("description"), rs.getObject("capacity", Integer.class),
                rs.getObject("remaining", Integer.class), rs.getString("application_mode"),
                rs.getString("eligibility"), rs.getString("materials")), id).stream().findFirst();
    }

    public Optional<UUID> lockOwner(UUID id) {
        return jdbc.query("SELECT owner_id FROM opportunity WHERE id = ? FOR UPDATE",
                (rs, row) -> rs.getObject("owner_id", UUID.class), id).stream().findFirst();
    }

    public boolean occupy(UUID id, int count) {
        return jdbc.update("""
                UPDATE opportunity SET occupied = occupied + ?
                WHERE id = ? AND status = 'RECRUITING' AND deadline_at > clock_timestamp()
                  AND capacity - occupied >= ?
                  AND (SELECT min(starts_at) FROM schedule WHERE opportunity_id = ?) > clock_timestamp()
                """, count, id, count, id) == 1;
    }

    // 仅在活动锁内、旧状态已确认释放后扣减，确保不出现负数占用。
    public boolean release(UUID id, int count) {
        return jdbc.update("""
                UPDATE opportunity SET occupied = occupied - ?
                WHERE id = ? AND occupied >= ?
                """, count, id, count) == 1;
    }

    public boolean unpublish(UUID id) {
        return jdbc.update("""
                UPDATE opportunity SET status = 'WITHDRAWN', occupied = 0
                WHERE id = ? AND status IN ('RECRUITING', 'IN_PROGRESS', 'ENDED')
                """, id) == 1;
    }

    public boolean withdraw(UUID id) {
        // 拿到行锁后按数据库实时时钟判断。线下活动按首次开始，问卷没有时段，按截止时间判断。
        return jdbc.update("""
                UPDATE opportunity o SET status = 'WITHDRAWN', occupied = 0
                WHERE o.id = ? AND o.status = 'RECRUITING'
                  AND CASE WHEN o.kind = 'SURVEY' THEN o.deadline_at
                           ELSE (SELECT min(starts_at) FROM schedule WHERE opportunity_id = o.id)
                      END > clock_timestamp()
                """, id) == 1;
    }

    public Instant currentTime() {
        return jdbc.queryForObject("SELECT clock_timestamp()", Timestamp.class).toInstant();
    }

    public void saveSurvey(UUID id, UUID owner, String title, String description, Instant deadline) {
        jdbc.update("""
                INSERT INTO opportunity(id, owner_id, kind, title, description, status, deadline_at)
                VALUES (?, ?, 'SURVEY', ?, ?, 'RECRUITING', ?)
                """, id, owner, title, description, Timestamp.from(deadline));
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
