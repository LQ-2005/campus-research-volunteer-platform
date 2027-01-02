package org.yanyuan.volunteer.opportunity.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.yanyuan.volunteer.audit.service.AuditService;
import org.yanyuan.volunteer.opportunity.dto.OpportunityDetail;
import org.yanyuan.volunteer.opportunity.dto.SurveyCreateRequest;
import org.yanyuan.volunteer.opportunity.service.OpportunityService;
import org.yanyuan.volunteer.opportunity.service.SurveyService;

@RestController
public class SurveyController extends PublicationErrors {
    private static final Logger log = LoggerFactory.getLogger(SurveyController.class);
    private final SurveyService surveys;
    private final AuditService audit;

    public SurveyController(SurveyService surveys, AuditService audit) {
        this.surveys = surveys;
        this.audit = audit;
    }

    @Operation(operationId = "publishSurveyEntry", summary = "SURVEY-01 发布线上问卷入口", tags = "外部问卷入口")
    @ApiResponse(responseCode = "201", description = "问卷已发布", useReturnTypeSchema = true)
    @PostMapping("/api/v1/opportunities/surveys")
    public ResponseEntity<OpportunityDetail> publishSurveyEntry(
            @CookieValue(name = "YY_SESSION", required = false) String token,
            @RequestBody SurveyCreateRequest request) {
        return ResponseEntity.status(201).cacheControl(CacheControl.noStore()).body(surveys.publish(token, request));
    }

    @ExceptionHandler(SurveyService.InvalidLinkException.class)
    ResponseEntity<OpportunityError> invalidLink() {
        return error(422, "LINK_PROTOCOL_INVALID", "请填写有效的 HTTP 或 HTTPS 问卷链接", "surveyUrl");
    }

    @ExceptionHandler(OpportunityService.ForbiddenException.class)
    ResponseEntity<OpportunityError> forbidden(OpportunityService.ForbiddenException ex) {
        var response = error(403, "FORBIDDEN", "仅组织者可发布问卷", null);
        var traceId = response.getBody().traceId();
        try {
            audit.recordSurveyDenied(ex.actor(), traceId);
        } catch (RuntimeException failure) {
            log.error("SURVEY-01 denied audit failed, traceId={}, exception={}", traceId, failure.getClass().getName());
        }
        return response;
    }
}
