package org.yanyuan.volunteer.opportunity.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import org.yanyuan.volunteer.account.service.AuthService;
import org.yanyuan.volunteer.opportunity.dto.Template;
import org.yanyuan.volunteer.opportunity.service.TemplateService;

@RestController
public class TemplateController {
    private static final Logger log = LoggerFactory.getLogger(TemplateController.class);
    private final TemplateService templates;

    public TemplateController(TemplateService templates) {
        this.templates = templates;
    }

    @Operation(operationId = "getOpportunityTemplate", summary = "TPL-01 获取活动类型模板", tags = "机会与模板")
    @GetMapping("/api/v1/opportunity-templates/{type}")
    public ResponseEntity<Template> getOpportunityTemplate(
            @CookieValue(name = "YY_SESSION", required = false) String token,
            @Parameter(schema = @Schema(implementation = Template.OpportunityType.class)) @PathVariable String type) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(templates.getTemplate(token, type));
    }

    @ExceptionHandler(AuthService.UnauthenticatedException.class)
    ResponseEntity<TemplateError> unauthenticated() {
        return error(401, "UNAUTHENTICATED", "请重新登录", null);
    }

    @ExceptionHandler(TemplateService.InvalidTypeException.class)
    ResponseEntity<TemplateError> invalidType() {
        return error(422, "FIELD_INVALID", "活动类型必须为 RESEARCH、VOLUNTEER 或 SURVEY", "type");
    }

    @ExceptionHandler(TemplateService.TemplateNotFoundException.class)
    ResponseEntity<TemplateError> missing() {
        return error(404, "RESOURCE_NOT_FOUND", "该活动类型暂无模板", null);
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<TemplateError> unavailable(Exception ex) {
        var response = error(500, "INTERNAL_ERROR", "模板查询失败，请稍后重试", null);
        log.error("TPL-01 failed, traceId={}, exception={}", response.getBody().traceId(), ex.getClass().getName());
        return response;
    }

    private ResponseEntity<TemplateError> error(int status, String code, String message, String field) {
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore())
                .body(new TemplateError(code, message, field, UUID.randomUUID(), List.of()));
    }

    private record TemplateError(String code, String message, String field, UUID traceId, List<?> details) {}
}
