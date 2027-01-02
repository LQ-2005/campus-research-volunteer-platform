package org.yanyuan.volunteer.audit.service;

import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.yanyuan.volunteer.audit.mapper.AuditRepository;

@Service
public class AuditService {
    private final AuditRepository events;

    public AuditService(AuditRepository events) {
        this.events = events;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordUnpublishDenied(UUID actor, UUID opportunity, UUID trace) {
        events.appendUnpublish(actor, opportunity, null, "DENIED", "无活动下架权限", trace);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void recordUnpublish(UUID actor, UUID opportunity, UUID decision, String reason) {
        events.appendUnpublish(actor, opportunity, decision, "SUCCESS", reason, UUID.randomUUID());
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void submitted(UUID actor, UUID opportunity, UUID application, UUID request, String status) {
        events.submitted(actor, opportunity, application, request, status);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void cancelled(UUID actor, UUID opportunity, UUID application, UUID request) {
        events.cancelled(actor, opportunity, application, request);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordCancelDenied(UUID actor, UUID opportunity, UUID application, UUID traceId) {
        events.appendCancelDenied(actor, opportunity, application, traceId);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void recordWithdrawal(UUID actor, UUID opportunity) {
        events.appendWithdrawal(actor, opportunity, UUID.randomUUID(), "SUCCESS", "组织者撤销活动");
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordWithdrawalDenied(UUID actor, UUID opportunity, UUID traceId) {
        events.appendWithdrawal(actor, opportunity, traceId, "DENIED", "无活动撤销权限");
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordRedirectDenied(UUID actor, UUID opportunity, UUID traceId) {
        events.appendRedirectDenied(actor, opportunity, traceId);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordSurveyDenied(UUID actor, UUID traceId) {
        events.appendSurveyDenied(actor, traceId);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void record(UUID actor, UUID decision, String result, String reason) {
        events.append(actor, decision, result, reason, UUID.randomUUID());
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordPublishDenied(UUID actor, UUID traceId) {
        events.appendPublishDenied(actor, traceId);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordDenied(UUID actor, UUID target, String reason, UUID traceId) {
        // application_id 引用活动报名，不能填入资格申请 ID。
        events.append(actor, null, "DENIED", reason + "，资格申请 " + target, traceId);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordRosterDenied(UUID actor, UUID opportunity, UUID traceId) {
        events.appendRosterDenied(actor, opportunity, traceId);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void recordRosterViewed(UUID actor, UUID opportunity) {
        events.appendRosterViewed(actor, opportunity);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void recordDecision(UUID actor, UUID opportunity, UUID application, UUID request, String result) {
        events.appendDecision(actor, opportunity, application, request, result);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordDecisionDenied(UUID actor, UUID opportunity, UUID application, UUID traceId) {
        events.appendDecisionDenied(actor, opportunity, application, traceId);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void queued(UUID actor, UUID opportunity, UUID waitlistId, UUID request) {
        events.appendQueued(actor, opportunity, waitlistId, request);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void left(UUID actor, UUID opportunity, UUID waitlistId) {
        events.appendLeft(actor, opportunity, waitlistId);
    }
}
