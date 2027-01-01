package org.yanyuan.volunteer.account.mapper;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import org.yanyuan.volunteer.account.dto.OrganizerApplication;

@Repository
public class OrganizerRequestRepository {
    private static final RowMapper<OrganizerApplication> APPLICATION = (rs, row) -> {
        var reviewedAt = rs.getTimestamp("reviewed_at");
        return new OrganizerApplication(
                rs.getObject("id", UUID.class), rs.getObject("applicant_id", UUID.class),
                rs.getString("status"), rs.getString("description"), null,
                rs.getTimestamp("submitted_at").toInstant(), reviewedAt == null ? null : reviewedAt.toInstant());
    };

    private final JdbcTemplate jdbc;

    public OrganizerRequestRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<UUID> applicant(UUID requestId) {
        return jdbc.queryForList("SELECT applicant_id FROM organizer_request WHERE id = ?", UUID.class, requestId)
                .stream().findFirst();
    }

    public Optional<OrganizerApplication> decide(UUID requestId, UUID applicant, boolean approve) {
        return jdbc.query("""
                UPDATE organizer_request SET status = ?, reviewed_at = now()
                WHERE id = ? AND applicant_id = ? AND status = 'PENDING'
                RETURNING id, applicant_id, status, description, submitted_at, reviewed_at
                """, APPLICATION, approve ? "APPROVED" : "REJECTED", requestId, applicant).stream().findFirst();
    }

    public long count(String status) {
        return jdbc.queryForObject("""
                SELECT count(*) FROM organizer_request
                WHERE status = COALESCE(?, status)
                """, Long.class, status);
    }

    public List<OrganizerApplication> findPage(String status, int size, long offset) {
        return jdbc.query("""
                SELECT id, applicant_id, status, description, submitted_at, reviewed_at
                FROM organizer_request
                WHERE status = COALESCE(?, status)
                ORDER BY submitted_at DESC, id DESC
                LIMIT ? OFFSET ?
                """, APPLICATION, status, size, offset);
    }

    public Optional<OrganizerApplication> findLatest(UUID applicantId) {
        return jdbc.query("""
                SELECT id, applicant_id, status, description, submitted_at, reviewed_at
                FROM organizer_request
                WHERE applicant_id = ?
                ORDER BY submitted_at DESC, id DESC
                LIMIT 1
                """, APPLICATION, applicantId).stream().findFirst();
    }

    public Optional<OrganizerApplication> save(UUID applicantId, String statement) {
        // 由部分唯一索引裁决并发提交，只将同一申请人的待审冲突映射为 409。
        return jdbc.query("""
                INSERT INTO organizer_request (id, applicant_id, description)
                VALUES (?, ?, ?)
                ON CONFLICT (applicant_id) WHERE status = 'PENDING' DO NOTHING
                RETURNING id, applicant_id, status, description, submitted_at, reviewed_at
                """, APPLICATION, UUID.randomUUID(), applicantId, statement).stream().findFirst();
    }
}
