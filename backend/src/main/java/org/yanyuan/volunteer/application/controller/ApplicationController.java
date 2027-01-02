package org.yanyuan.volunteer.application.controller;

import static org.yanyuan.volunteer.application.dto.ApplicationResult.error;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.media.Content;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.yanyuan.volunteer.account.service.AuthService;
import org.yanyuan.volunteer.application.dto.ApplicationCreateRequest;
import org.yanyuan.volunteer.application.dto.ApplicationDetail;
import org.yanyuan.volunteer.application.dto.ApplicationResult;
import org.yanyuan.volunteer.application.dto.PageOfApplications;
import org.yanyuan.volunteer.application.service.ApplicationQueryService;
import org.yanyuan.volunteer.application.service.ApplicationService;
import org.yanyuan.volunteer.audit.service.AuditService;

@RestController
public class ApplicationController {
    private static final Logger log = LoggerFactory.getLogger(ApplicationController.class);
    private final ApplicationService applications;
    private final ApplicationQueryService details;
    private final AuditService audit;
    private final boolean enabled;

    public ApplicationController(ApplicationService applications, ApplicationQueryService details, AuditService audit,
                                 @Value("${app.application.enabled}") boolean enabled) {
        this.applications = applications;
        this.details = details;
        this.audit = audit;
        this.enabled = enabled;
    }

    @Operation(operationId = "submitApplication", summary = "APP-01 提交活动报名", tags = "匹配与报名")
    @ApiResponse(responseCode = "201", content = @Content(schema =
            @Schema(implementation = ApplicationResult.ApplicationCreateResponse.class)))
    @PostMapping("/api/v1/opportunities/{opportunityId}/applications")
    public ResponseEntity<?> submitApplication(@CookieValue(name = "YY_SESSION", required = false) String token,
            @PathVariable UUID opportunityId, @RequestHeader("Idempotency-Key") String requestKey,
            @RequestBody ApplicationCreateRequest request) {
        if (!enabled) return missing();
        UUID key;
        try {
            key = UUID.fromString(requestKey);
            if (!key.toString().equalsIgnoreCase(requestKey)) return malformed();
        } catch (IllegalArgumentException ex) {
            return malformed();
        }
        // 每次调用从事务代理进入。仅在暂时性故障已回滚后，使用原键重试一次。
        try {
            return response(applications.submit(token, opportunityId, request, key));
        } catch (TransientDataAccessException retryable) {
            return response(applications.submit(token, opportunityId, request, key));
        }
    }

    @Operation(operationId = "listMyApplications", summary = "APP-02 查看我的报名", tags = "匹配与报名")
    @GetMapping("/api/v1/me/applications")
    public ResponseEntity<PageOfApplications> listMyApplications(
            @CookieValue(name = "YY_SESSION", required = false) String token,
            @Parameter(schema = @Schema(allowableValues = {"PENDING", "CONFIRMED", "CANCELLED", "REJECTED",
                    "EXPIRED", "COMPLETED", "ABSENT", "INVALIDATED"}))
            @RequestParam(required = false) String status,
            @Parameter(schema = @Schema(minimum = "1")) @RequestParam(defaultValue = "1") int page,
            @Parameter(schema = @Schema(minimum = "1", maximum = "20")) @RequestParam(defaultValue = "20") int size) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(applications.listMine(token, status, page, size));
    }

    @Operation(operationId = "getApplicationDetail", summary = "APP-03 查看单条报名", tags = "匹配与报名")
    @ApiResponse(responseCode = "200", content = @Content(schema =
            @Schema(implementation = ApplicationDetail.class)))
    @GetMapping("/api/v1/applications/{applicationId}")
    public ResponseEntity<?> getApplicationDetail(@CookieValue(name = "YY_SESSION", required = false) String token,
            @PathVariable UUID applicationId) {
        if (!enabled) return missing();
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(details.getDetail(token, applicationId));
    }

    private ResponseEntity<?> missing() {
        return response(error(404, "RESOURCE_NOT_FOUND", "资源不存在"));
    }

    @ExceptionHandler(ApplicationQueryService.NotFoundException.class)
    ResponseEntity<?> applicationNotFound() {
        return response(error(404, "RESOURCE_NOT_FOUND", "报名不存在"));
    }

    @ExceptionHandler(ApplicationQueryService.DeniedException.class)
    ResponseEntity<?> applicationDenied(ApplicationQueryService.DeniedException ex) {
        var result = error(403, "FORBIDDEN", "无权查看该报名");
        var traceId = ((ApplicationResult.ErrorBody) result.body()).traceId();
        try {
            audit.recordApplicationViewDenied(ex.actor(), ex.opportunity(), ex.application(), traceId);
        } catch (RuntimeException failure) {
            log.error("APP-03 denied audit failed, traceId={}, exception={}", traceId, failure.getClass().getName());
        }
        return response(result);
    }

    @ExceptionHandler({HttpMessageNotReadableException.class, MissingRequestHeaderException.class})
    ResponseEntity<?> malformed() {
        return enabled ? response(error(400, "INVALID_REQUEST", "请求格式或幂等键无效")) : missing();
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    ResponseEntity<?> invalidParameter(MethodArgumentTypeMismatchException ex) {
        if ("applicationId".equals(ex.getName())) {
            return enabled ? response(error(404, "RESOURCE_NOT_FOUND", "报名不存在")) : missing();
        }
        if ("opportunityId".equals(ex.getName()) && !enabled) return missing();
        return response(error(400, "INVALID_REQUEST", "请求参数类型错误", ex.getName(), List.of()));
    }

    @ExceptionHandler(AuthService.UnauthenticatedException.class)
    ResponseEntity<?> unauthenticated() {
        return response(error(401, "UNAUTHENTICATED", "请重新登录"));
    }

    @ExceptionHandler(ApplicationService.ForbiddenException.class)
    ResponseEntity<?> forbidden() {
        return response(error(403, "FORBIDDEN", "仅参与者可查看我的报名"));
    }

    @ExceptionHandler(ApplicationService.InvalidQueryException.class)
    ResponseEntity<?> invalidQuery(ApplicationService.InvalidQueryException ex) {
        return response(error(422, "FIELD_INVALID", "查询参数无效", ex.field(), List.of()));
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<?> failed(Exception ex) {
        var result = error(500, "INTERNAL_ERROR", "报名处理失败，请稍后重试");
        log.error("Application request failed, traceId={}, exception={}",
                ((ApplicationResult.ErrorBody) result.body()).traceId(), ex.getClass().getName());
        return response(result);
    }

    private ResponseEntity<?> response(ApplicationResult result) {
        var builder = ResponseEntity.status(result.status()).cacheControl(CacheControl.noStore());
        if (result.status() == 429) builder.header(HttpHeaders.RETRY_AFTER, "60");
        return builder.body(result.body());
    }
}
