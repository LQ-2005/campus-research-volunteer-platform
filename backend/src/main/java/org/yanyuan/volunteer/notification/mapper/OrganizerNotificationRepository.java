package org.yanyuan.volunteer.notification.mapper;

import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class OrganizerNotificationRepository {
    private final JdbcTemplate jdbc;

    public OrganizerNotificationRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void unpublished(Set<UUID> recipients, UUID decision, UUID opportunity) {
        jdbc.batchUpdate("""
                INSERT INTO notification(id, recipient_id, event_id, type, content)
                VALUES (?, ?, ?, 'OPPORTUNITY_WITHDRAWN', ?)
                """, recipients, 100, (ps, recipient) -> {
            ps.setObject(1, UUID.randomUUID());
            ps.setObject(2, recipient);
            ps.setObject(3, decision);
            ps.setString(4, "活动 " + opportunity + " 已由运营者下架。");
        });
    }

    public void rejected(UUID recipient, UUID decision) {
        jdbc.update("""
                INSERT INTO notification(id, recipient_id, event_id, type, content)
                VALUES (?, ?, ?, 'ORGANIZER_REQUEST_REJECTED', '组织者资格申请未通过，请在个人中心查看驳回原因。')
                """, UUID.randomUUID(), recipient, decision);
    }
}
