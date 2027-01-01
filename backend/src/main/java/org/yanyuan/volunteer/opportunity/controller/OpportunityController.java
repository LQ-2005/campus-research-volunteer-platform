package org.yanyuan.volunteer.opportunity.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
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
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.yanyuan.volunteer.account.service.AuthService;
import org.yanyuan.volunteer.audit.service.AuditService;
import org.yanyuan.volunteer.opportunity.dto.OpportunityCreateRequest;
import org.yanyuan.volunteer.opportunity.dto.OpportunityDetail;
import org.yanyuan.volunteer.opportunity.service.OpportunityService;
import org.yanyuan.volunteer.opportunity.service.TemplateService;

@RestController
public class OpportunityController {
    private static final Logger log = LoggerFactory.getLogger(OpportunityController.class);
    private final OpportunityService opportunities;
    private final AuditService audit;

    public OpportunityController(OpportunityService opportunities, AuditService audit) {
        this.opportunities = opportunities;
        this.audit = audit;
    }

    @Operation(operationId = "publishOpportunity", summary = "OPP-03 发布调研或志愿活动", tags = "机会与模板")
    @ApiResponse(responseCode = "201", description = "活动已发布", useReturnTypeSchema = true)
    @PostMapping("/api/v1/opportunities")
    public ResponseEntity<OpportunityDetail> publishOpportunity(
            @CookieValue(name = "YY_SESSION", required = false) String token,
            @RequestBody OpportunityCreateRequest request) {
        return ResponseEntity.status(201).cacheControl(CacheControl.noStore()).body(opportunities.publish(token, request));
    }

    @ExceptionHandler(AuthService.UnauthenticatedException.class)
    ResponseEntity<PublishError> unauthenticated() {
        return error(401, "UNAUTHENTICATED", "请重新登录", null);
    }

    @ExceptionHandler(OpportunityService.ForbiddenException.class)
    ResponseEntity<PublishError> forbidden(OpportunityService.ForbiddenException ex) {
        var response = error(403, "FORBIDDEN", "仅具备组织者资格的用户可发布活动", null);
        UUID traceId = response.getBody().traceId();
        try {
            audit.recordPublishDenied(ex.actor(), traceId);
        } catch (RuntimeException failure) {
            log.error("OPP-03 denied audit failed, traceId={}, exception={}", traceId, failure.getClass().getName());
        }
        return response;
    }

    @ExceptionHandler(TemplateService.InvalidFieldException.class)
    ResponseEntity<PublishError> invalidField(TemplateService.InvalidFieldException ex) {
        return error(422, "FIELD_INVALID", "活动字段缺失或无效", ex.field());
    }

    @ExceptionHandler(OpportunityService.InvalidTimeException.class)
    ResponseEntity<PublishError> invalidTime(OpportunityService.InvalidTimeException ex) {
        return error(422, "TIME_RANGE_INVALID", "报名截止时间或活动时段无效", ex.field());
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<PublishError> malformed() {
        return error(400, "INVALID_REQUEST", "请求格式错误", null);
    }

    @ExceptionHandler(OpportunityService.TooManyAttemptsException.class)
    ResponseEntity<PublishError> limited() {
        return error(429, "TOO_MANY_ATTEMPTS", "发布请求过于频繁", null);
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<PublishError> unavailable(Exception ex) {
        var response = error(500, "INTERNAL_ERROR", "活动发布失败，请稍后重试", null);
        log.error("OPP-03 failed, traceId={}, exception={}", response.getBody().traceId(), ex.getClass().getName());
        return response;
    }

    private ResponseEntity<PublishError> error(int status, String code, String message, String field) {
        var response = ResponseEntity.status(status).cacheControl(CacheControl.noStore());
        if (status == 429) response.header(HttpHeaders.RETRY_AFTER, "60");
        return response.body(new PublishError(code, message, field, UUID.randomUUID(), List.of()));
    }

    private record PublishError(String code, String message, String field, UUID traceId, List<?> details) {}
}
