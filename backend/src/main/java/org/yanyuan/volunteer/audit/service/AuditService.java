package org.yanyuan.volunteer.audit.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.yanyuan.volunteer.audit.mapper.AuditRepository;

@Service
public class AuditService {
    private static final Logger log = LoggerFactory.getLogger(AuditService.class);
    private final AuditRepository events;

    public AuditService(AuditRepository events) {
        this.events = events;
    }

    // 由控制器在业务事务回滚后调用，单条写入独立提交，失败仍返回原 403。
    public void recordAccessDenied(UUID actor, String action, UUID traceId) {
        try {
            events.appendAccessDenied(actor, action, "FORBIDDEN", traceId);
        } catch (RuntimeException failure) {
            log.error("Denied audit failed, action={}, traceId={}, exception={}",
                    action, traceId, failure.getClass().getName());
        }
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void record(UUID actor, UUID decision, String result, String reason) {
        events.append(actor, decision, result, reason, UUID.randomUUID());
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordPublishDenied(UUID actor, UUID traceId) {
        events.appendAccessDenied(actor, "OPP-03", "无有效组织者发布权限", traceId);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordDenied(UUID actor, UUID target, String reason, UUID traceId) {
        // application_id 引用活动报名，不能填入资格申请 ID。
        events.append(actor, null, "DENIED", reason + "，资格申请 " + target, traceId);
    }
}
