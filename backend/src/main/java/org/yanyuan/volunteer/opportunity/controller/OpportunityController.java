package org.yanyuan.volunteer.opportunity.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.yanyuan.volunteer.audit.service.AuditService;
import org.yanyuan.volunteer.opportunity.dto.OpportunityCreateRequest;
import org.yanyuan.volunteer.opportunity.dto.OpportunityDetail;
import org.yanyuan.volunteer.opportunity.dto.OpportunityUpdateRequest;
import org.yanyuan.volunteer.opportunity.dto.PageOfOpportunitySummaries;
import org.yanyuan.volunteer.opportunity.dto.Template.OpportunityType;
import org.yanyuan.volunteer.opportunity.service.OpportunityQueryService;
import org.yanyuan.volunteer.opportunity.service.OpportunityService;

@RestController
public class OpportunityController extends PublicationErrors {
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

    @Operation(operationId = "getOpportunityDetail", summary = "OPP-02 查看活动详情", tags = "机会与模板")
    @GetMapping("/api/v1/opportunities/{opportunityId}")
    public ResponseEntity<OpportunityDetail> getOpportunityDetail(
            @CookieValue(name = "YY_SESSION", required = false) String token,
            @PathVariable UUID opportunityId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(queries.getDetail(token, opportunityId));
    }

    @ExceptionHandler(OpportunityQueryService.NotFoundException.class)
    ResponseEntity<OpportunityError> notFound() {
        return error(404, "RESOURCE_NOT_FOUND", "活动不存在或不可见", null);
    }

    @ExceptionHandler(OpportunityQueryService.InvalidFilterException.class)
    ResponseEntity<OpportunityError> invalidFilter(OpportunityQueryService.InvalidFilterException ex) {
        return error(422, "FIELD_INVALID", "活动筛选条件无效", ex.field());
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    ResponseEntity<OpportunityError> invalidParameter(MethodArgumentTypeMismatchException ex) {
        if ("opportunityId".equals(ex.getName())) return notFound();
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

    @Operation(operationId = "updateOpportunity", summary = "OPP-04 修改活动", tags = "机会与模板")
    @ApiResponse(responseCode = "200", description = "变更已生效", useReturnTypeSchema = true)
    @ApiResponse(responseCode = "202", description = "扩大披露范围需审核，暂不生效", useReturnTypeSchema = true)
    @PatchMapping("/api/v1/opportunities/{opportunityId}")
    public ResponseEntity<OpportunityDetail> updateOpportunity(
            @CookieValue(name = "YY_SESSION", required = false) String token,
            @PathVariable UUID opportunityId, @RequestBody OpportunityUpdateRequest request) {
        var detail = opportunities.update(token, opportunityId, request);
        return ResponseEntity.status(detail.reviewRequired() ? 202 : 200).cacheControl(CacheControl.noStore()).body(detail);
    }

    @ExceptionHandler(OpportunityService.ConflictException.class)
    ResponseEntity<OpportunityError> conflict() {
        return error(409, "STATE_CONFLICT", "当前活动不可修改或名额低于已占用数", null);
    }

    @ExceptionHandler(OpportunityService.UpdateDeniedException.class)
    ResponseEntity<OpportunityError> updateDenied(OpportunityService.UpdateDeniedException ex) {
        var response = error(403, "FORBIDDEN", "仅组织者可修改本人发布的活动", null);
        var trace = response.getBody().traceId();
        try {
            audit.recordUpdateDenied(ex.actor(), ex.opportunity(), trace);
        } catch (RuntimeException failure) {
            log.error("OPP-04 denied audit failed, traceId={}, exception={}", trace, failure.getClass().getName());
        }
        return response;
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

    @ExceptionHandler(OpportunityService.InvalidTimeException.class)
    ResponseEntity<OpportunityError> invalidTime(OpportunityService.InvalidTimeException ex) {
        return error(422, "TIME_RANGE_INVALID", "报名截止时间或活动时段无效", ex.field());
    }
}
