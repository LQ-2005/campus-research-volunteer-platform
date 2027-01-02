package org.yanyuan.volunteer.governance.controller;

import io.swagger.v3.oas.annotations.Operation;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.yanyuan.volunteer.account.service.AuthService;
import org.yanyuan.volunteer.audit.service.AuditService;
import org.yanyuan.volunteer.governance.dto.ReasonRequest;
import org.yanyuan.volunteer.governance.service.OpportunityReviewService;
import org.yanyuan.volunteer.opportunity.dto.OpportunityDetail;
import org.yanyuan.volunteer.opportunity.service.OpportunityQueryService;
import org.yanyuan.volunteer.opportunity.service.WithdrawalService;

@RestController
public class OpportunityReviewController {
    private static final Logger log = LoggerFactory.getLogger(OpportunityReviewController.class);
    private final OpportunityReviewService reviews;
    private final AuditService audit;

    public OpportunityReviewController(OpportunityReviewService reviews, AuditService audit) {
        this.reviews = reviews;
        this.audit = audit;
    }

    @Operation(operationId = "unpublishOpportunity", summary = "OPP-06 运营者下架违规活动", tags = "举报、审核、治理、统计与导出")
    @PostMapping("/api/v1/opportunities/{opportunityId}/unpublish")
    public ResponseEntity<OpportunityDetail> unpublishOpportunity(
            @CookieValue(name = "YY_SESSION", required = false) String token,
            @PathVariable UUID opportunityId, @RequestBody ReasonRequest request) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(reviews.unpublish(token, opportunityId, request.reason()));
    }

    @ExceptionHandler(OpportunityReviewService.Denied.class)
    ResponseEntity<ReviewError> denied(OpportunityReviewService.Denied ex) {
        var response = error(403, "FORBIDDEN", "仅运营者可下架他人发布的活动");
        UUID trace = response.getBody().traceId();
        try {
            audit.recordUnpublishDenied(ex.actor, ex.target, trace);
        } catch (RuntimeException failure) {
            log.error("OPP-06 denied audit failed, traceId={}, exception={}", trace, failure.getClass().getName());
        }
        return response;
    }

    @ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentTypeMismatchException.class})
    ResponseEntity<ReviewError> invalid() {
        return error(400, "INVALID_REQUEST", "活动编号或下架原因无效");
    }

    @ExceptionHandler(AuthService.UnauthenticatedException.class)
    ResponseEntity<ReviewError> unauthenticated() {
        return error(401, "UNAUTHENTICATED", "请重新登录");
    }

    @ExceptionHandler(OpportunityQueryService.NotFoundException.class)
    ResponseEntity<ReviewError> missing() {
        return error(404, "RESOURCE_NOT_FOUND", "活动不存在");
    }

    @ExceptionHandler(WithdrawalService.ConflictException.class)
    ResponseEntity<ReviewError> conflict() {
        return error(409, "STATE_CONFLICT", "当前状态不允许下架");
    }

    @ExceptionHandler(OpportunityReviewService.TooManyAttemptsException.class)
    ResponseEntity<ReviewError> limited() {
        return error(429, "TOO_MANY_ATTEMPTS", "下架请求过于频繁");
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<ReviewError> failed(Exception ex) {
        var response = error(500, "INTERNAL_ERROR", "下架失败，请稍后重试");
        log.error("OPP-06 failed, traceId={}, exception={}", response.getBody().traceId(), ex.getClass().getName());
        return response;
    }

    private ResponseEntity<ReviewError> error(int status, String code, String message) {
        var response = ResponseEntity.status(status).cacheControl(CacheControl.noStore());
        if (status == 429) response.header(HttpHeaders.RETRY_AFTER, "60");
        return response.body(new ReviewError(code, message, null, UUID.randomUUID(), List.of()));
    }

    private record ReviewError(String code, String message, String field, UUID traceId, List<?> details) {}
}
