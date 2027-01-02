package org.yanyuan.volunteer.application.service;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.yanyuan.volunteer.account.service.AuthService;
import org.yanyuan.volunteer.application.dto.ApplicationDetail;
import org.yanyuan.volunteer.application.mapper.ApplicationDetailRepository;
import org.yanyuan.volunteer.audit.service.AuditService;
import org.yanyuan.volunteer.audit.service.DisclosureService;
import org.yanyuan.volunteer.opportunity.service.OpportunityAccess;

@Service
public class ApplicationQueryService {
    private static final Set<String> CONFIRMED_STATUSES = Set.of("CONFIRMED", "COMPLETED", "ABSENT");
    private final AuthService auth;
    private final ApplicationDetailRepository applications;
    private final DisclosureService disclosures;
    private final OpportunityAccess activities;
    private final AuditService audit;

    public ApplicationQueryService(AuthService auth, ApplicationDetailRepository applications,
                                   DisclosureService disclosures, OpportunityAccess activities, AuditService audit) {
        this.auth = auth;
        this.applications = applications;
        this.disclosures = disclosures;
        this.activities = activities;
        this.audit = audit;
    }

    @Transactional(isolation = Isolation.REPEATABLE_READ)
    public ApplicationDetail getDetail(String token, UUID applicationId) {
        var user = auth.current(token);
        UUID actor = user.accountId();
        var row = applications.find(applicationId).orElseThrow(NotFoundException::new);
        boolean self = actor.equals(row.participantId());
        // 组织者身份按活动归属与当前角色判定；运营者只读且不获得联系方式。
        boolean organizer = !self && actor.equals(row.ownerId())
                && user.roles().contains("ORGANIZER") && !user.roles().contains("ADMIN");
        boolean operator = !self && !organizer && auth.isAdministrator(token);
        if (!self && !organizer && !operator) {
            throw new DeniedException(actor, applicationId, row.opportunityId());
        }

        var viewer = self ? DisclosureService.Viewer.SELF
                : organizer ? DisclosureService.Viewer.ORGANIZER : DisclosureService.Viewer.OPERATOR;
        var declared = organizer ? activities.disclosureFields(row.opportunityId()) : java.util.List.<String>of();
        var visible = disclosures.contact(applicationId, viewer,
                CONFIRMED_STATUSES.contains(row.status()), declared, applications.currentTime());
        ApplicationDetail.Contact contact = visible.fields().isEmpty() ? null
                : new ApplicationDetail.Contact(visible.fields().get("name"), visible.fields().get("phone"));
        if (organizer || operator) {
            audit.recordApplicationView(actor, row.opportunityId(), applicationId);
        }
        return new ApplicationDetail(row.id(), row.opportunityId(), row.title(), row.status(), row.submittedAt(),
                row.startAt(), row.endAt(), contact, visible.expired(), null);
    }

    public static class NotFoundException extends RuntimeException {}

    public static class DeniedException extends RuntimeException {
        private final UUID actor;
        private final UUID application;
        private final UUID opportunity;

        DeniedException(UUID actor, UUID application, UUID opportunity) {
            this.actor = actor;
            this.application = application;
            this.opportunity = opportunity;
        }

        public UUID actor() { return actor; }
        public UUID application() { return application; }
        public UUID opportunity() { return opportunity; }
    }
}
