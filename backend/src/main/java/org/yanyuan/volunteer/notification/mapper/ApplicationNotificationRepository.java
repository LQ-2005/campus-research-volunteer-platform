package org.yanyuan.volunteer.notification.mapper;

import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class ApplicationNotificationRepository {
    private final JdbcTemplate jdbc;

    public ApplicationNotificationRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public void confirmed(UUID actor, UUID application, boolean mail) {
        UUID notification = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO notification(id, recipient_id, event_id, type, content)
                VALUES (?, ?, ?, 'APPLICATION_CONFIRMED', '报名已确认，请在我的报名中查看活动安排。')
                """, notification, actor, application);
        if (mail) {
            jdbc.update("""
                    INSERT INTO mail_outbox(id, notification_id, delivery_key, next_attempt_at)
                    VALUES (?, ?, ?, clock_timestamp())
                    """, UUID.randomUUID(), notification, application + ":" + actor + ":EMAIL");
        }
    }
}
