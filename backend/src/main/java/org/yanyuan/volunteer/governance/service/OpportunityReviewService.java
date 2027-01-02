package org.yanyuan.volunteer.governance.service;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import java.time.Duration;
import java.util.HashSet;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.yanyuan.volunteer.account.service.AuthService;
import org.yanyuan.volunteer.application.service.RegistrationAccess;
import org.yanyuan.volunteer.audit.service.AuditService;
import org.yanyuan.volunteer.governance.mapper.DecisionRepository;
import org.yanyuan.volunteer.notification.service.OrganizerNotificationService;
import org.yanyuan.volunteer.opportunity.dto.OpportunityDetail;
import org.yanyuan.volunteer.opportunity.service.OpportunityGovernanceAccess;
import org.yanyuan.volunteer.opportunity.service.OpportunityQueryService;
import org.yanyuan.volunteer.waitlist.service.WaitlistAccess;

@Service
public class OpportunityReviewService {
    private final boolean enabled;
    private final AuthService auth;
    private final OpportunityGovernanceAccess opportunities;
    private final RegistrationAccess registrations;
    private final WaitlistAccess waitlist;
    private final DecisionRepository decisions;
    private final AuditService audit;
    private final OrganizerNotificationService notifications;
    private final OpportunityQueryService queries;
    private final Cache<UUID, AtomicInteger> attempts = Caffeine.newBuilder()
            .maximumSize(10_000).expireAfterWrite(Duration.ofMinutes(1)).build();

    public OpportunityReviewService(@Value("${app.opportunity.unpublish-enabled}") boolean enabled, AuthService auth,
                                    OpportunityGovernanceAccess opportunities, RegistrationAccess registrations,
                                    WaitlistAccess waitlist, DecisionRepository decisions, AuditService audit,
                                    OrganizerNotificationService notifications, OpportunityQueryService queries) {
        this.enabled = enabled;
        this.auth = auth;
        this.opportunities = opportunities;
        this.registrations = registrations;
        this.waitlist = waitlist;
        this.decisions = decisions;
        this.audit = audit;
        this.notifications = notifications;
        this.queries = queries;
    }

    @Transactional
    public OpportunityDetail unpublish(String token, UUID id, String reason) {
        if (!enabled) throw new OpportunityQueryService.NotFoundException();
        UUID actor = auth.current(token).accountId();
        if (!auth.isAdministrator(token)) throw new Denied(actor, id);
        if (attempts.get(actor, key -> new AtomicInteger()).incrementAndGet() > 60) {
            throw new TooManyAttemptsException();
        }
        UUID owner = opportunities.lockOwner(id);
        if (owner.equals(actor) || !auth.isAdministrator(token)) throw new Denied(actor, id);
        opportunities.unpublish(id);
        var recipients = new HashSet<>(registrations.invalidateForWithdrawal(id));
        recipients.addAll(waitlist.invalidateForWithdrawal(id));
        recipients.add(owner);
        UUID decision = decisions.unpublish(actor, id, reason);
        audit.recordUnpublish(actor, id, decision, reason);
        notifications.unpublished(recipients, decision, id);
        return queries.getDetail(token, id);
    }

    public static class TooManyAttemptsException extends RuntimeException {}

    public static class Denied extends RuntimeException {
        public final UUID actor;
        public final UUID target;

        Denied(UUID actor, UUID target) {
            this.actor = actor;
            this.target = target;
        }
    }
}
