package org.yanyuan.volunteer.opportunity.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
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
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.yanyuan.volunteer.account.service.AuthService;
import org.yanyuan.volunteer.audit.service.AuditService;
import org.yanyuan.volunteer.opportunity.dto.OpportunityCreateRequest;
import org.yanyuan.volunteer.opportunity.dto.OpportunityDetail;
import org.yanyuan.volunteer.opportunity.dto.PageOfOpportunitySummaries;
import org.yanyuan.volunteer.opportunity.dto.Template.OpportunityType;
import org.yanyuan.volunteer.opportunity.service.OpportunityQueryService;
import org.yanyuan.volunteer.opportunity.service.OpportunityService;
import org.yanyuan.volunteer.opportunity.service.TemplateService;

@RestController
public class OpportunityController {
    private static final Logger log = LoggerFactory.getLogger(OpportunityController.class);
    private final OpportunityService opportunities;
    private final OpportunityQueryService queries;
    private final AuditService audit;

    public OpportunityController(OpportunityService opportunities, OpportunityQueryService queries, AuditService audit) {
        this.opportunities = opportunities;
        this.queries = queries;
        this.audit = audit;
    }

    @Operation(operationId = "searchOpportunities", summary = "OPP-01 浏览与筛选活动列表", tags = "机会与模板")
    @GetMapping("/api/v1/opportunities")
    public ResponseEntity<PageOfOpportunitySummaries> searchOpportunities(
            @CookieValue(name = "YY_SESSION", required = false) String token,
            @Parameter(schema = @Schema(implementation = OpportunityType.class)) @RequestParam(required = false) String type,
            @RequestParam(required = false) String keyword,
            @Parameter(schema = @Schema(format = "date-time")) @RequestParam(required = false) String timeFrom,
            @Parameter(schema = @Schema(format = "date-time")) @RequestParam(required = false) String timeTo,
            @Parameter(schema = @Schema(minimum = "1")) @RequestParam(defaultValue = "1") int page,
            @Parameter(schema = @Schema(minimum = "1", maximum = "20")) @RequestParam(defaultValue = "20") int size) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(queries.search(token, type, keyword, timeFrom, timeTo, page, size));
    }

    @Operation(operationId = "listMyOpportunities", summary = "OPP-07 查看本人发布的活动", tags = "机会与模板")
    @GetMapping("/api/v1/me/opportunities")
    public ResponseEntity<PageOfOpportunitySummaries> listMyOpportunities(
            @CookieValue(name = "YY_SESSION", required = false) String token,
            @Parameter(schema = @Schema(implementation = OpportunityQueryService.OpportunityStatus.class))
            @RequestParam(required = false) String status,
            @Parameter(schema = @Schema(minimum = "1")) @RequestParam(defaultValue = "1") int page,
            @Parameter(schema = @Schema(minimum = "1", maximum = "20")) @RequestParam(defaultValue = "20") int size) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(queries.listMine(token, status, page, size));
    }

    @ExceptionHandler(OpportunityQueryService.OrganizerRequiredException.class)
    ResponseEntity<OpportunityError> organizerRequired(OpportunityQueryService.OrganizerRequiredException ex) {
        var response = error(403, "FORBIDDEN", "仅组织者可查看本人发布的活动", null);
        audit.recordAccessDenied(ex.actor(), "OPP-07", response.getBody().traceId());
        return response;
    }

    @ExceptionHandler(OpportunityQueryService.InvalidFilterException.class)
    ResponseEntity<OpportunityError> invalidFilter(OpportunityQueryService.InvalidFilterException ex) {
        return error(422, "FIELD_INVALID", "活动筛选条件无效", ex.field());
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    ResponseEntity<OpportunityError> invalidPage(MethodArgumentTypeMismatchException ex) {
        return error(422, "FIELD_INVALID", "分页参数必须为整数", ex.getName());
    }

    @ExceptionHandler(OpportunityQueryService.InvalidRangeException.class)
    ResponseEntity<OpportunityError> invalidRange() {
        return error(422, "TIME_RANGE_INVALID", "筛选结束时间不能早于开始时间", "timeTo");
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
    ResponseEntity<OpportunityError> unauthenticated() {
        return error(401, "UNAUTHENTICATED", "请重新登录", null);
    }

    @ExceptionHandler(OpportunityService.ForbiddenException.class)
    ResponseEntity<OpportunityError> forbidden(OpportunityService.ForbiddenException ex) {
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
    ResponseEntity<OpportunityError> invalidField(TemplateService.InvalidFieldException ex) {
        return error(422, "FIELD_INVALID", "活动字段缺失或无效", ex.field());
    }

    @ExceptionHandler(OpportunityService.InvalidTimeException.class)
    ResponseEntity<OpportunityError> invalidTime(OpportunityService.InvalidTimeException ex) {
        return error(422, "TIME_RANGE_INVALID", "报名截止时间或活动时段无效", ex.field());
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

    private ResponseEntity<OpportunityError> error(int status, String code, String message, String field) {
        var response = ResponseEntity.status(status).cacheControl(CacheControl.noStore());
        if (status == 429) response.header(HttpHeaders.RETRY_AFTER, "60");
        return response.body(new OpportunityError(code, message, field, UUID.randomUUID(), List.of()));
    }

    private record OpportunityError(String code, String message, String field, UUID traceId, List<?> details) {}
}
