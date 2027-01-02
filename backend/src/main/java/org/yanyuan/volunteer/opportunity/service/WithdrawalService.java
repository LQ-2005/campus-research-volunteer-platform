package org.yanyuan.volunteer.opportunity.service;

import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.yanyuan.volunteer.account.service.AccountAccess;
import org.yanyuan.volunteer.account.service.AuthService;
import org.yanyuan.volunteer.application.service.RegistrationAccess;
import org.yanyuan.volunteer.audit.service.AuditService;
import org.yanyuan.volunteer.opportunity.dto.OpportunityDetail;
import org.yanyuan.volunteer.opportunity.mapper.OpportunityRepository;
import org.yanyuan.volunteer.waitlist.service.WaitlistAccess;

@Service
public class WithdrawalService {
    private final boolean enabled;
    private final AuthService auth;
    private final AccountAccess accounts;
    private final OpportunityService publishing;
    private final OpportunityRepository opportunities;
    private final RegistrationAccess registrations;
    private final WaitlistAccess waitlist;
    private final AuditService audit;
    private final OpportunityQueryService queries;

    public WithdrawalService(@Value("${app.opportunity.withdraw-enabled}") boolean enabled, AuthService auth,
                             AccountAccess accounts, OpportunityService publishing, OpportunityRepository opportunities,
                             RegistrationAccess registrations, WaitlistAccess waitlist, AuditService audit,
                             OpportunityQueryService queries) {
        this.enabled = enabled;
        this.auth = auth;
        this.accounts = accounts;
        this.publishing = publishing;
        this.opportunities = opportunities;
        this.registrations = registrations;
        this.waitlist = waitlist;
        this.audit = audit;
        this.queries = queries;
    }

    @Transactional
    public OpportunityDetail withdraw(String token, UUID id) {
        if (!enabled) throw new OpportunityQueryService.NotFoundException();
        auth.current(token);
        // ADR-003：先锁活动，再锁账号复核资格，最后终止相关业务记录。
        var owner = opportunities.lockOwner(id).orElseThrow(OpportunityQueryService.NotFoundException::new);
        var actor = accounts.lockPublisher(token);
        if (!actor.canPublish() || !owner.equals(actor.accountId())) throw new DeniedException(actor.accountId(), id);
        publishing.countAttempt(owner);
        if (!opportunities.withdraw(id)) throw new ConflictException();
        registrations.invalidateForWithdrawal(id);
        waitlist.invalidateForWithdrawal(id);
        audit.recordWithdrawal(owner, id);
        return queries.getDetail(token, id);
    }

    public static class ConflictException extends RuntimeException {}

    public static class DeniedException extends RuntimeException {
        private final UUID actor;
        private final UUID opportunity;

        DeniedException(UUID actor, UUID opportunity) {
            this.actor = actor;
            this.opportunity = opportunity;
        }

        public UUID actor() { return actor; }
        public UUID opportunity() { return opportunity; }
    }
}
