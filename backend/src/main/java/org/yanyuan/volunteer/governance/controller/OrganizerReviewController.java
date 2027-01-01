package org.yanyuan.volunteer.governance.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Schema;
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
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.yanyuan.volunteer.account.dto.OrganizerApplication;
import org.yanyuan.volunteer.account.dto.PageOfOrganizerApplications;
import org.yanyuan.volunteer.account.service.AuthService;
import org.yanyuan.volunteer.account.service.OrganizerQualificationService;
import org.yanyuan.volunteer.audit.service.AuditService;
import org.yanyuan.volunteer.governance.dto.OrganizerApplicationDecisionRequest;
import org.yanyuan.volunteer.governance.service.OrganizerReviewService;

@RestController
public class OrganizerReviewController {
    private static final Logger log = LoggerFactory.getLogger(OrganizerReviewController.class);
    private final OrganizerReviewService reviews;
    private final AuditService audit;

    public OrganizerReviewController(OrganizerReviewService reviews, AuditService audit) {
        this.reviews = reviews;
        this.audit = audit;
    }

    @Operation(operationId = "decideOrganizerApplication", summary = "ROLE-04 审核组织者资格申请", tags = "组织者资格")
    @PostMapping("/api/v1/admin/organizer-applications/{applicationId}/decision")
    public ResponseEntity<OrganizerApplication> decideOrganizerApplication(
            @CookieValue(name = "YY_SESSION", required = false) String token,
            @PathVariable UUID applicationId, @RequestBody OrganizerApplicationDecisionRequest request) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(reviews.decide(token, applicationId, request));
    }

    @ExceptionHandler(OrganizerReviewService.DecisionDenied.class)
    ResponseEntity<ReviewError> denied(OrganizerReviewService.DecisionDenied ex) {
        var response = ex instanceof OrganizerReviewService.SelfActionException
                ? error(422, "SELF_ACTION_NOT_ALLOWED", "不能审核本人的申请", null)
                : error(403, "FORBIDDEN", "仅运营者可审核组织者资格申请", null);
        var body = response.getBody();
        // 业务事务已回滚，独立记录拒绝。审计故障不放行请求。
        try {
            audit.recordDenied(ex.actor, ex.target, body.code(), body.traceId());
        } catch (RuntimeException failure) {
            log.error("ROLE-04 denied audit failed, traceId={}, exception={}", body.traceId(), failure.getClass().getName());
        }
        return response;
    }

    @ExceptionHandler(OrganizerQualificationService.ApplicationNotFoundException.class)
    ResponseEntity<ReviewError> missing() {
        return error(404, "RESOURCE_NOT_FOUND", "组织者资格申请不存在", null);
    }

    @ExceptionHandler(OrganizerQualificationService.StateConflictException.class)
    ResponseEntity<ReviewError> conflict(OrganizerQualificationService.StateConflictException ex) {
        return error(409, "STATE_CONFLICT", ex.getMessage(), null);
    }

    @ExceptionHandler(OrganizerReviewService.TooManyAttemptsException.class)
    ResponseEntity<ReviewError> limited() {
        return error(429, "TOO_MANY_ATTEMPTS", "审核请求过于频繁", null);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<ReviewError> malformedBody() {
        return error(400, "INVALID_REQUEST", "请求格式错误", null);
    }

    @Operation(operationId = "listOrganizerApplications", summary = "ROLE-03 查看组织者资格申请（运营者）", tags = "组织者资格")
    @GetMapping("/api/v1/admin/organizer-applications")
    public ResponseEntity<PageOfOrganizerApplications> listOrganizerApplications(
            @CookieValue(name = "YY_SESSION", required = false) String token,
            @Parameter(schema = @Schema(allowableValues = {"PENDING", "APPROVED", "REJECTED"}))
            @RequestParam(required = false) String status,
            @Parameter(schema = @Schema(minimum = "1")) @RequestParam(defaultValue = "1") int page,
            @Parameter(schema = @Schema(minimum = "1", maximum = "20")) @RequestParam(defaultValue = "20") int size) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(reviews.list(token, status, page, size));
    }

    @ExceptionHandler(AuthService.UnauthenticatedException.class)
    ResponseEntity<ReviewError> unauthenticated() {
        return error(401, "UNAUTHENTICATED", "请重新登录", null);
    }

    @ExceptionHandler(OrganizerReviewService.ForbiddenException.class)
    ResponseEntity<ReviewError> forbidden(OrganizerReviewService.ForbiddenException ex) {
        var response = error(403, "FORBIDDEN", "仅运营者可查看组织者资格申请列表", null);
        audit.recordAccessDenied(ex.actor, "ROLE-03", response.getBody().traceId());
        return response;
    }

    @ExceptionHandler(OrganizerReviewService.InvalidQueryException.class)
    ResponseEntity<ReviewError> invalidQuery(OrganizerReviewService.InvalidQueryException ex) {
        return error(422, "FIELD_INVALID", "请求字段缺失或无效", ex.field());
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    ResponseEntity<ReviewError> malformed(MethodArgumentTypeMismatchException ex) {
        return error(400, "INVALID_REQUEST", "请求参数类型错误", ex.getName());
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<ReviewError> unavailable(Exception ex) {
        var response = error(500, "INTERNAL_ERROR", "申请处理失败，请稍后重试", null);
        log.error("Organizer review failed, traceId={}, exception={}", response.getBody().traceId(), ex.getClass().getName());
        return response;
    }

    private ResponseEntity<ReviewError> error(int status, String code, String message, String field) {
        UUID traceId = UUID.randomUUID();
        if (status == 403) log.warn("Organizer review forbidden, traceId={}", traceId);
        var response = ResponseEntity.status(status).cacheControl(CacheControl.noStore());
        if (status == 429) response.header(HttpHeaders.RETRY_AFTER, "60");
        return response.body(new ReviewError(code, message, field, traceId, List.of()));
    }

    private record ReviewError(String code, String message, String field, UUID traceId, List<?> details) {}
}
