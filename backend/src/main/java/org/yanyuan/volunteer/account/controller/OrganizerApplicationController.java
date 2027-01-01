package org.yanyuan.volunteer.account.controller;

import jakarta.servlet.http.HttpServletRequest;
import org.yanyuan.volunteer.audit.service.AuditService;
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
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.yanyuan.volunteer.account.dto.OrganizerApplication;
import org.yanyuan.volunteer.account.dto.OrganizerApplicationCreateRequest;
import org.yanyuan.volunteer.account.service.AuthService;
import org.yanyuan.volunteer.account.service.OrganizerQualificationService;

@RestController
public class OrganizerApplicationController {
    private static final Logger log = LoggerFactory.getLogger(OrganizerApplicationController.class);
    private final OrganizerQualificationService qualifications;

    private final AuditService audit;

    public OrganizerApplicationController(OrganizerQualificationService qualifications, AuditService audit) {
        this.audit = audit;
        this.qualifications = qualifications;
    }

    @Operation(operationId = "getMyOrganizerApplication", summary = "ROLE-02 查看本人组织者资格申请", tags = "组织者资格")
    @GetMapping("/api/v1/me/organizer-application")
    public ResponseEntity<OrganizerApplication> getMyOrganizerApplication(
            @CookieValue(name = "YY_SESSION", required = false) String token) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(qualifications.latest(token));
    }

    @Operation(operationId = "submitOrganizerApplication", summary = "ROLE-01 提交组织者资格申请", tags = "组织者资格")
    @PostMapping("/api/v1/me/organizer-application")
    public ResponseEntity<OrganizerApplication> submitOrganizerApplication(
            @CookieValue(name = "YY_SESSION", required = false) String token,
            @RequestBody OrganizerApplicationCreateRequest request) {
        return ResponseEntity.status(201).cacheControl(CacheControl.noStore())
                .body(qualifications.apply(token, request));
    }

    @ExceptionHandler(AuthService.UnauthenticatedException.class)
    ResponseEntity<ApplicationError> unauthenticated() {
        return error(401, "UNAUTHENTICATED", "请重新登录", null);
    }

    @ExceptionHandler(OrganizerQualificationService.ForbiddenException.class)
    ResponseEntity<ApplicationError> forbidden(OrganizerQualificationService.ForbiddenException ex, HttpServletRequest request) {
        var response = error(403, "FORBIDDEN", "仅参与者可访问组织者资格申请", null);
        audit.recordAccessDenied(ex.actor, "POST".equals(request.getMethod()) ? "ROLE-01" : "ROLE-02", response.getBody().traceId());
        return response;
    }

    @ExceptionHandler(OrganizerQualificationService.ApplicationNotFoundException.class)
    ResponseEntity<ApplicationError> notFound() {
        return error(404, "RESOURCE_NOT_FOUND", "尚未提交组织者资格申请", null);
    }

    @ExceptionHandler(OrganizerQualificationService.StateConflictException.class)
    ResponseEntity<ApplicationError> conflict(OrganizerQualificationService.StateConflictException ex) {
        return error(409, "STATE_CONFLICT", ex.getMessage(), null);
    }

    @ExceptionHandler(OrganizerQualificationService.InvalidStatementException.class)
    ResponseEntity<ApplicationError> invalidStatement() {
        return error(422, "FIELD_INVALID", "申请说明不能为空，且不能超过 500 个字符", "statement");
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<ApplicationError> malformed() {
        return error(400, "INVALID_REQUEST", "请求格式错误", null);
    }

    @ExceptionHandler(OrganizerQualificationService.TooManyAttemptsException.class)
    ResponseEntity<ApplicationError> tooManyAttempts() {
        return error(429, "TOO_MANY_ATTEMPTS", "提交申请过于频繁", null);
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<ApplicationError> unavailable(Exception ex) {
        var response = error(500, "INTERNAL_ERROR", "组织者资格申请处理失败，请稍后重试", null);
        log.error("Organizer application failed, traceId={}, exception={}", response.getBody().traceId(), ex.getClass().getName());
        return response;
    }

    private ResponseEntity<ApplicationError> error(int status, String code, String message, String field) {
        var response = ResponseEntity.status(status).cacheControl(CacheControl.noStore());
        if (status == 429) response.header(HttpHeaders.RETRY_AFTER, "60");
        UUID traceId = UUID.randomUUID();
        if (status == 403) log.warn("Organizer application forbidden, traceId={}", traceId);
        return response.body(new ApplicationError(code, message, field, traceId, List.of()));
    }

    private record ApplicationError(String code, String message, String field, UUID traceId, List<?> details) {}
}
