package org.yanyuan.volunteer.opportunity.controller;

import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.yanyuan.volunteer.account.service.AuthService;
import org.yanyuan.volunteer.opportunity.service.OpportunityService;
import org.yanyuan.volunteer.opportunity.service.TemplateService;

abstract class PublicationErrors {
    private static final Logger log = LoggerFactory.getLogger(PublicationErrors.class);

    @ExceptionHandler(AuthService.UnauthenticatedException.class)
    ResponseEntity<OpportunityError> unauthenticated() {
        return error(401, "UNAUTHENTICATED", "请重新登录", null);
    }

    @ExceptionHandler(TemplateService.InvalidFieldException.class)
    ResponseEntity<OpportunityError> invalidField(TemplateService.InvalidFieldException ex) {
        return error(422, "FIELD_INVALID", "活动字段缺失或无效", ex.field());
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<OpportunityError> malformed() {
        return error(400, "INVALID_REQUEST", "请求格式错误", null);
    }

    @ExceptionHandler(OpportunityService.TooManyAttemptsException.class)
    ResponseEntity<OpportunityError> limited() {
        return error(429, "TOO_MANY_ATTEMPTS", "发布请求过于频繁", null);
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<OpportunityError> unavailable(Exception ex) {
        var response = error(500, "INTERNAL_ERROR", "活动请求处理失败，请稍后重试", null);
        log.error("Opportunity request failed, traceId={}, exception={}", response.getBody().traceId(), ex.getClass().getName());
        return response;
    }

    ResponseEntity<OpportunityError> error(int status, String code, String message, String field) {
        var response = ResponseEntity.status(status).cacheControl(CacheControl.noStore());
        if (status == 429) response.header(HttpHeaders.RETRY_AFTER, "60");
        return response.body(new OpportunityError(code, message, field, UUID.randomUUID(), List.of()));
    }

    record OpportunityError(String code, String message, String field, UUID traceId, List<?> details) {}
}
