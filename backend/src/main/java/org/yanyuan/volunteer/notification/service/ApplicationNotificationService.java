package org.yanyuan.volunteer.notification.service;

import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.yanyuan.volunteer.notification.mapper.ApplicationNotificationRepository;

@Service
public class ApplicationNotificationService {
    private final ApplicationNotificationRepository notifications;

    public ApplicationNotificationService(ApplicationNotificationRepository notifications) {
        this.notifications = notifications;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void confirmed(UUID actor, UUID application, boolean mail) {
        notifications.confirmed(actor, application, mail);
    }
}
