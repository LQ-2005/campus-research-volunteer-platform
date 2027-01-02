package org.yanyuan.volunteer.audit.mapper;

import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class AuditRepository {
    private final JdbcTemplate jdbc;

    public AuditRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void appendUnpublish(UUID actor, UUID opportunity, UUID decision, String result, String reason, UUID trace) {
        jdbc.update("""
                INSERT INTO audit_event(id, actor_id, opportunity_id, decision_id, action, result, reason, request_id)
                VALUES (?, ?, (SELECT id FROM opportunity WHERE id = ?), ?, 'OPP-06', ?, ?, ?)
                """, UUID.randomUUID(), actor, opportunity, decision, result, reason, trace);
    }

    public void submitted(UUID actor, UUID opportunity, UUID application, UUID request, String status) {
        jdbc.update("""
                INSERT INTO audit_event(id, actor_id, opportunity_id, application_id, action, result, request_id)
                VALUES (?, ?, ?, ?, 'APP-01', ?, ?)
                """, UUID.randomUUID(), actor, opportunity, application, status, request);
    }

    public void cancelled(UUID actor, UUID opportunity, UUID application, UUID request) {
        jdbc.update("""
                INSERT INTO audit_event(id, actor_id, opportunity_id, application_id, action, result, request_id)
                VALUES (?, ?, ?, ?, 'APP-04', 'CANCELLED', ?)
                """, UUID.randomUUID(), actor, opportunity, application, request);
    }

    public void appendCancelDenied(UUID actor, UUID opportunity, UUID application, UUID trace) {
        jdbc.update("""
                INSERT INTO audit_event(id, actor_id, opportunity_id, application_id, action, result, reason, request_id)
                VALUES (?, ?, ?, ?, 'APP-04', 'DENIED', '仅报名人本人可取消报名', ?)
                """, UUID.randomUUID(), actor, opportunity, application, trace);
    }

    public void appendWithdrawal(UUID actor, UUID opportunity, UUID traceId, String result, String reason) {
        jdbc.update("""
                INSERT INTO audit_event(id, actor_id, opportunity_id, action, result, reason, request_id)
                VALUES (?, ?, ?, 'OPP-05', ?, ?, ?)
                """, UUID.randomUUID(), actor, opportunity, result, reason, traceId);
    }

    public void appendPublishDenied(UUID actor, UUID traceId) {
        jdbc.update("""
                INSERT INTO audit_event(id, actor_id, action, result, reason, request_id)
                VALUES (?, ?, 'OPP-03', 'DENIED', '无有效组织者发布权限', ?)
                """, UUID.randomUUID(), actor, traceId);
    }

    public void appendRedirectDenied(UUID actor, UUID opportunity, UUID traceId) {
        jdbc.update("""
                INSERT INTO audit_event(id, actor_id, opportunity_id, action, result, reason, request_id)
                VALUES (?, ?, ?, 'SURVEY-02', 'DENIED', '无问卷跳转权限', ?)
                """, UUID.randomUUID(), actor, opportunity, traceId);
    }

    public void appendSurveyDenied(UUID actor, UUID traceId) {
        jdbc.update("""
                INSERT INTO audit_event(id, actor_id, action, result, reason, request_id)
                VALUES (?, ?, 'SURVEY-01', 'DENIED', '无有效组织者发布权限', ?)
                """, UUID.randomUUID(), actor, traceId);
    }

    public void append(UUID actor, UUID decision, String result, String reason, UUID traceId) {
        jdbc.update("""
                INSERT INTO audit_event(id, actor_id, decision_id, action, result, reason, request_id)
                VALUES (?, ?, ?, 'ROLE-04', ?, ?, ?)
                """, UUID.randomUUID(), actor, decision, result, reason, traceId);
    }

    public void appendRosterDenied(UUID actor, UUID opportunity, UUID trace) {
        jdbc.update("""
                INSERT INTO audit_event(id, actor_id, opportunity_id, action, result, reason, request_id)
                VALUES (?, ?, ?, 'LIST-01', 'DENIED', '仅本活动组织者或运营者可查看报名名单', ?)
                """, UUID.randomUUID(), actor, opportunity, trace);
    }

    public void appendRosterViewed(UUID actor, UUID opportunity) {
        jdbc.update("""
                INSERT INTO audit_event(id, actor_id, opportunity_id, action, result, reason, request_id)
                VALUES (?, ?, ?, 'LIST-01', 'SUCCESS', '运营者查看报名名单', ?)
                """, UUID.randomUUID(), actor, opportunity, UUID.randomUUID());
    }

    public void appendDecision(UUID actor, UUID opportunity, UUID application, UUID request, String result) {
        jdbc.update("""
                INSERT INTO audit_event(id, actor_id, opportunity_id, application_id, action, result, request_id)
                VALUES (?, ?, ?, ?, 'LIST-02', ?, ?)
                """, UUID.randomUUID(), actor, opportunity, application, result, request);
    }

    public void appendDecisionDenied(UUID actor, UUID opportunity, UUID application, UUID trace) {
        jdbc.update("""
                INSERT INTO audit_event(id, actor_id, opportunity_id, application_id, action, result, reason, request_id)
                VALUES (?, ?, ?, ?, 'LIST-02', 'DENIED', '仅本活动组织者可审核报名', ?)
                """, UUID.randomUUID(), actor, opportunity, application, trace);
    }

    public void appendQueued(UUID actor, UUID opportunity, UUID waitlistId, UUID request) {
        jdbc.update("""
                INSERT INTO audit_event(id, actor_id, opportunity_id, action, result, request_id)
                VALUES (?, ?, ?, 'WL-01', 'WAITING', ?)
                """, UUID.randomUUID(), actor, opportunity, request);
    }

    public void appendLeft(UUID actor, UUID opportunity, UUID waitlistId) {
        jdbc.update("""
                INSERT INTO audit_event(id, actor_id, opportunity_id, action, result, request_id)
                VALUES (?, ?, ?, 'WL-02', 'CANCELLED', ?)
                """, UUID.randomUUID(), actor, opportunity, waitlistId);
    }
}
