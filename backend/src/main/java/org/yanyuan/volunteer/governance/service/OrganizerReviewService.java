package org.yanyuan.volunteer.governance.service;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import java.time.Duration;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.yanyuan.volunteer.account.dto.OrganizerApplication;
import org.yanyuan.volunteer.account.dto.PageOfOrganizerApplications;
import org.yanyuan.volunteer.account.service.AuthService;
import org.yanyuan.volunteer.account.service.QualificationAccess;
import org.yanyuan.volunteer.audit.service.AuditService;
import org.yanyuan.volunteer.governance.dto.OrganizerApplicationDecisionRequest;
import org.yanyuan.volunteer.governance.mapper.DecisionRepository;
import org.yanyuan.volunteer.notification.service.OrganizerNotificationService;

@Service
public class OrganizerReviewService {
    private static final Set<String> STATUSES = Set.of("PENDING", "APPROVED", "REJECTED");
    private final AuthService auth;
    private final QualificationAccess qualifications;
    private final DecisionRepository decisions;
    private final AuditService audit;
    private final OrganizerNotificationService notifications;
    private final Cache<UUID, AtomicInteger> attempts = Caffeine.newBuilder()
            .maximumSize(10_000).expireAfterWrite(Duration.ofMinutes(1)).build();

    public OrganizerReviewService(AuthService auth, QualificationAccess qualifications, DecisionRepository decisions,
                                  AuditService audit, OrganizerNotificationService notifications) {
        this.auth = auth;
        this.qualifications = qualifications;
        this.decisions = decisions;
        this.audit = audit;
        this.notifications = notifications;
    }

    @Transactional
    public OrganizerApplication decide(String token, UUID requestId, OrganizerApplicationDecisionRequest request) {
        UUID actor = auth.current(token).accountId();
        if (!auth.isAdministrator(token)) throw new DecisionDenied(actor, requestId);
        if (attempts.get(actor, key -> new AtomicInteger()).incrementAndGet() > 60) {
            throw new TooManyAttemptsException();
        }
        boolean approve = "APPROVE".equals(request.decision());
        if (!approve && !"REJECT".equals(request.decision())) throw new InvalidQueryException("decision");
        String reason = request.reason();
        if (reason != null && (reason.indexOf(0) >= 0 || reason.codePointCount(0, reason.length()) > 500)) {
            throw new InvalidQueryException("reason");
        }
        if (reason == null || reason.isBlank()) {
            if (!approve) throw new InvalidQueryException("reason");
            reason = "审核通过";
        }
        reason = reason.strip();
        UUID applicant = qualifications.lockApplicant(actor, requestId);
        if (actor.equals(applicant)) throw new SelfActionException(actor, requestId);
        if (!auth.isAdministrator(token)) throw new DecisionDenied(actor, requestId);
        var result = qualifications.applyDecision(requestId, applicant, approve);
        UUID decisionId = decisions.save(actor, requestId, request.decision(), reason);
        if (!approve) notifications.rejected(applicant, decisionId);
        audit.record(actor, decisionId, result.status(), reason);
        return result.withConclusion(reason);
    }

    public static class TooManyAttemptsException extends RuntimeException {}

    public static class DecisionDenied extends RuntimeException {
        public final UUID actor;
        public final UUID target;

        DecisionDenied(UUID actor, UUID target) {
            this.actor = actor;
            this.target = target;
        }
    }

    public static class SelfActionException extends DecisionDenied {
        SelfActionException(UUID actor, UUID target) { super(actor, target); }
    }

    // 总数与当前页使用同一快照，避免并发提交造成分页信息不一致。
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PageOfOrganizerApplications list(String token, String status, int page, int size) {
        if (!auth.isAdministrator(token)) throw new ForbiddenException(auth.current(token).accountId());
        if (status != null && !STATUSES.contains(status)) throw new InvalidQueryException("status");
        if (page < 1) throw new InvalidQueryException("page");
        if (size < 1 || size > 20) throw new InvalidQueryException("size");
        return qualifications.listApplications(status, page, size);
    }

    public static class ForbiddenException extends RuntimeException {
        public final UUID actor;
        ForbiddenException(UUID actor) { this.actor = actor; }
    }

    public static class InvalidQueryException extends RuntimeException {
        private final String field;

        InvalidQueryException(String field) {
            this.field = field;
        }

        public String field() { return field; }
    }
}
