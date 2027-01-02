package org.yanyuan.volunteer.notification.service;

import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.yanyuan.volunteer.notification.mapper.OrganizerNotificationRepository;

@Service
public class OrganizerNotificationService {
    private final OrganizerNotificationRepository notifications;

    public OrganizerNotificationService(OrganizerNotificationRepository notifications) {
        this.notifications = notifications;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void unpublished(Set<UUID> recipients, UUID decision, UUID opportunity) {
        notifications.unpublished(recipients, decision, opportunity);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void rejected(UUID recipient, UUID decision) {
        notifications.rejected(recipient, decision);
    }
}
