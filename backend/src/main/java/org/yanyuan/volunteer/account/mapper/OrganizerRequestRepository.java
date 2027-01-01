package org.yanyuan.volunteer.account.mapper;

import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.yanyuan.volunteer.account.dto.OrganizerApplication;

@Repository
public class OrganizerRequestRepository {
    private final JdbcTemplate jdbc;

    public OrganizerRequestRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<OrganizerApplication> save(UUID applicantId, String statement) {
        // 由部分唯一索引裁决并发提交，只将同一申请人的待审冲突映射为 409。
        return jdbc.query("""
                INSERT INTO organizer_request (id, applicant_id, description)
                VALUES (?, ?, ?)
                ON CONFLICT (applicant_id) WHERE status = 'PENDING' DO NOTHING
                RETURNING id, applicant_id, status, description, submitted_at
                """, (rs, row) -> new OrganizerApplication(
                rs.getObject("id", UUID.class), rs.getObject("applicant_id", UUID.class),
                rs.getString("status"), rs.getString("description"), null,
                rs.getTimestamp("submitted_at").toInstant(), null),
                UUID.randomUUID(), applicantId, statement).stream().findFirst();
    }
}
